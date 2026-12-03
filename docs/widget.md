# Embeddable widget

The widget is served by the backend at `/embed/chat.js`. It is framework-free, Shadow-DOM isolated, and requires no build step on the customer site.

## 1. Install

```html
<script
  src="https://chat.example.com/embed/chat.js"
  data-key="pk_live_..."
  data-api="https://chat.example.com"
  defer></script>
```

Place it before `</body>`. `defer` is recommended; the script is safe with `async` too.

| Attribute | Required | Description |
| --- | --- | --- |
| `data-key` | yes | Tenant public key from 管理后台 → 嵌入设置 |
| `data-api` | no | API base; defaults to the script URL's origin |
| `data-title` | no | Reserved; title comes from server config |
| `data-theme` | no | Reserved; theme comes from server config |

Only the first script instance mounts. If you include the script twice (for example in a CMS layout and a page), the duplicate exits silently.

## 2. What the visitor sees

- A 58 px launcher at bottom-right (or bottom-left per tenant settings).
- A 380×580 panel on desktop; full-screen sheet below 520 px.
- Title, greeting, suggested questions, theme color and position from the server.
- Streaming answer, typing indicator, stop button, source cards, retry on failure.
- A subtle "由 ChatBetter 提供技术支持" footer.

The widget uses a Shadow DOM host with `z-index: 2147483000`; host CSS cannot style it, and it does not use global CSS classes. It injects a `<style>` inside the shadow root.

## 3. Public API calls

```text
GET  /api/v1/public/embed/{key}/config
POST /api/v1/public/embed/{key}/chat/stream
POST /api/v1/public/embed/{key}/chat        (fallback)
```

- No admin bearer token is sent.
- `Origin` is set by the browser; the backend checks it against the tenant allowlist.
- Requests use `credentials: 'omit'`; no cookies are involved.
- The key is visible by design. Rotate it in settings if abused.

## 4. Sessions

- `visitorId` is generated once and stored in `localStorage` (`cbn_visitor`).
- `sessionId` is stored in `localStorage` (`cbn_session`) in a map keyed by public key, so a visitor does not reuse a session across different widgets.
- Rendered messages are stored in `sessionStorage` (`cbn_messages_<key>`), capped at 40.
- The clear button removes the current session/messages but keeps the visitor id.
- Storage failures (private mode, blocked storage) are handled; the widget continues in memory.

The server validates `sessionId + visitorId + tenant`; a guessed session id without the visitor id creates a new session instead of leaking history.

## 5. CSP / SPA integration

Suggested CSP additions on the customer site:

```text
script-src 'self' https://chat.example.com;
connect-src https://chat.example.com;
style-src 'self' 'unsafe-inline';
```

- No external fonts or images are loaded.
- The panel style is an inline `<style>` in Shadow DOM, so `'unsafe-inline'` for styles is usually required. If your CSP forbids it, self-host a modified widget that injects an external CSS file (not provided).
- For a single-page app, include the script in the root document once; client-side route changes do not require re-injection.
- If the site is served from a subpath and `data-api` includes a path, the widget preserves the path. Example: `data-api="https://example.com/chat"`.

## 6. Local demo

```bash
cd client/widget
python -m http.server 5500
# open http://localhost:5500/demo.html
```

`demo.html` includes:

```html
<script src="http://localhost:8080/embed/chat.js"
        data-key="pk_demo_local_dev"
        data-api="http://localhost:8080" defer></script>
```

Start the backend and ensure the demo origin is allowed. For the seeded demo tenant, `allowedOrigins=["*"]`; for a real tenant add `http://localhost:5500`.

## 7. Theming

Server-side settings:

- `title` (≤120 chars)
- `welcomeMessage` (≤1000)
- `primaryColor` (`#RRGGBB`)
- `position` (`BOTTOM_RIGHT` / `BOTTOM_LEFT`)
- suggestions are currently fixed by the backend.

The widget validates the color and derives a contrast-safe text color. It does not accept arbitrary CSS from the server.

## 8. Accessibility

- Dialog semantics (`role="dialog"`, `aria-modal`).
- Live region for new messages.
- Labelled launcher, close, send, stop, clear, source expand controls.
- Escape closes the panel; focus returns to the launcher.
- Reduced-motion media query disables pulse/entrance animations.
- Scroll-to-bottom only when the visitor is near the bottom.

## 9. Troubleshooting

| Problem | Cause | Fix |
| --- | --- | --- |
| Nothing appears | missing/invalid `data-key`; console warning | copy the key from settings |
| "客服配置加载失败" | API unreachable / 404 / CORS | check `data-api`, network tab, allowedOrigins |
| CORS error in console | origin not allowed | add exact origin in 嵌入设置 |
| Answer never streams | proxy buffering / CSP connect-src | disable buffering; allow API origin |
| 429 | rate limit | wait; tune rate limit or proxy |
| Old key still in browser | cached script/page | hard refresh and update snippet |
| Panel behind a modal | host modal z-index > 2147483000 | raise modal below it or adjust widget z-index (source edit) |
