# ChromaDB 够不够？为什么本项目选 pgvector

## 直接回答

**ChromaDB 对「单租户、小规模、只做向量检索的 Demo」是够用的；对「多租户 + 文档/任务/会话/权限 + 一键私有化」的产品，不够作为唯一数据库。**

本项目的选择是：

- **PostgreSQL + pgvector**：租户、用户、文档、章节、切片、任务、会话、消息、向量全部在一个事务系统里。
- **MinIO**：原始文件。
- **Ollama**：本地模型。

这不是说 Chroma 不好，而是它的职责是向量数据库，不是业务系统记录（system of record）。

---

## 1. Chroma 能做什么

- 本地/嵌入式客户端，几分钟就能跑起来。
- 存储 collection + documents + embeddings + metadata。
- 支持 metadata `where` 过滤和相似度检索。
- 适合原型、个人知识库、单租户 RAG、Notebook 实验。

如果需求只是：**一个公司、一个知识库、几百份文档、一个聊天入口**，Chroma + 一个简单的文件目录甚至就够。

## 2. 为什么本项目的多租户不建议只靠 Chroma

| 需求 | Chroma 单库 | PostgreSQL + pgvector |
| --- | --- | --- |
| 租户、用户、角色、JWT | 需要另建关系库 | 同一库、同一事务 |
| 文档 → 章节 → 切片 → 任务的外键/级联 | 无关系模型 | 完整 FK/级联/唯一约束 |
| 学习任务状态、进度、失败重试 | 需要额外表 | 原生表 + SQL 查询 |
| 会话/消息持久化 | 需要额外表 | 原生表 |
| 跨租户强制过滤 | metadata filter 是查询条件，不是权限边界 | `@TenantId` + 显式 `tenant_id` + 可选 RLS |
| 事务一致性 | 向量和元数据可能两份 | 同一事务 |
| 备份/恢复 | 两套系统，顺序敏感 | 一个 `pg_dump` + MinIO |
| 运维组件数 | +1 个服务 | PostgreSQL 已在技术栈 |
| SQL 审计/分析 | 弱 | 强 |
| 规模 | 中小规模好 | 几百万切片可接受（HNSW） |
| 多语言全文/模糊检索 | 需自己实现 | pg_trgm / 扩展 |

### “metadata filter 也是隔离” 的误区

Chroma 的 `where={"tenant_id": "..."}` 只有在查询代码写了这个条件时才生效。它不是一个数据库账号级别的安全边界。一个漏写条件的新接口就会串数据。

关系库也不是自动安全，但可以用：

- Hibernate 判别器自动加条件；
- 原生 SQL 集中审查；
- 数据库账号 + RLS 做第二层。

本项目的设计目标就是让「忘记写 tenant_id」尽可能难以发生，并且在原生 SQL 里显式写出来。

## 3. 性能与规模

pgvector HNSW 在单机 PostgreSQL 上通常可以服务数十万到数百万向量，具体取决于：

- 向量维度（本项目 1024）；
- `m` / `ef_construction` / `ef_search`；
- 可用内存（HNSW 索引常驻内存效果最好）；
- 过滤条件的选择性；
- 查询并发。

Chroma 在更大规模、需要独立扩缩容、或者需要托管向量服务时更有优势。**不要只看 benchmark 数字**：你的切片长度、语言、过滤条件、召回要求都会改变结果。

建议用自己的 1,000 条真实问题做一次 `hit@k` + P95 延迟测试，再决定是否拆出独立向量库。

## 4. 如果一定要用 Chroma

可行的架构：

```text
PostgreSQL（租户/用户/文档/任务/会话/消息）
        │
        ├── 写入/更新 Chunk 时同步写 Chroma collection
        │
        └── 查询时先 PostgreSQL 校验租户/文档状态，再查 Chroma
```

必须解决：

1. **双写一致性**：Chroma 写失败、PostgreSQL 提交失败、重试幂等。
2. **删除级联**：删除文档时同步删除向量；失败要有补偿任务。
3. **租户隔离**：每租户一个 collection 或强制 metadata 过滤 + 服务端封装；collection 数量爆炸要设计。
4. **鉴权**：Chroma Server 不要直接暴露公网；通过后端代理。
5. **备份**：Chroma 持久化目录 + PostgreSQL 的备份时间点要能对上。
6. **版本升级**：Chroma 的 API/存储格式变化要与应用版本一起管理。

如果只是单租户 Demo，可以直接 Chroma + 本地文件，不需要本项目这么重。

## 5. 何时该换成专用向量库

考虑 Qdrant / Milvus / Weaviate / Chroma Server / 云向量服务，当出现：

- 向量规模 > 500 万～1000 万，且单机 PostgreSQL 内存/延迟顶不住；
- 需要独立的向量扩缩容、分片、多副本；
- 需要多模态（图片/音频）向量；
- 需要复杂的向量索引调参/多租户 collection 管理；
- 已有专职向量数据库运维能力。

迁移时保留 `RetrievalService` 接口边界：把“向量候选查询”替换成外部服务，PostgreSQL 继续做系统记录和词法兜底。不要把租户/权限/任务状态搬到向量库。

## 6. 本项目的具体取舍

- 向量列固定 `vector(1024)`，对应 `bge-m3`。
- HNSW 余弦索引 + `pg_trgm` GIN 索引。
- 检索使用向量 + 词法 RRF 融合。
- 没有引入 Chroma 依赖，减少一键部署的组件数量。
- 没有实现 `VectorStore` 抽象；如果要做多后端，建议先抽出接口再迁移。

## 7. 一句话总结

> Chroma 是一个很好的向量检索组件，但它不是这个产品的数据库。把这个系统做成“一个 PostgreSQL + 一个 MinIO + 一个 Ollama”的一键部署，比“PostgreSQL + Chroma + MinIO + Ollama + 双写补偿”更适合当前目标。
