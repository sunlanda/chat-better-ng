/* global angular: false */
(function () {
  'use strict';

  /* ================================================================== *
   * ApiService: every HTTP call used by the admin console.
   * ================================================================== */

  angular.module('chatBetterAdmin').factory('ApiService', ['$http', 'APP',
    function ($http, APP) {
      var CODE_MESSAGES = {
        INVALID_CREDENTIALS: '租户、邮箱或密码不正确。',
        TENANT_DISABLED: '该租户已被禁用，请联系平台管理员。',
        TENANT_NOT_FOUND: '租户不存在，请检查 Slug 是否填写正确。',
        UNAUTHORIZED: '登录状态已过期，请重新登录。',
        FORBIDDEN: '没有权限执行该操作。',
        DOCUMENT_NOT_FOUND: '文档不存在或已被删除。',
        DOCUMENT_BUSY: '文档正在学习中，请稍后再试。',
        JOB_NOT_FOUND: '学习任务不存在或已被移除。',
        VALIDATION_ERROR: '提交的内容不符合要求，请检查后重试。',
        FILE_TOO_LARGE: '文件超过 30 MB 上限。',
        UNSUPPORTED_FILE: '不支持的文件类型，请上传 PDF / DOC / DOCX / TXT / MD。',
        TOO_MANY_FILES: '单次最多上传 20 个文件。',
        TOO_MANY_DOCUMENTS: '单次最多学习 50 份文档。',
        NO_FILES: '请选择至少一个文件。',
        EMPTY_FILE: '文件内容为空，无法处理。',
        SERVER_BUSY: '服务繁忙，请稍后再试。',
        CHAT_FAILED: '客服暂时无法回答，请稍后重试。',
        RATE_LIMITED: '请求过于频繁，请稍后再试。',
        PUBLIC_KEY_INVALID: '公开密钥无效，请检查嵌入代码。',
        ORIGIN_NOT_ALLOWED: '当前来源不在允许列表中。',
        MESSAGE_TOO_LONG: '问题不能超过 2,000 字。'
      };

      function base(path) {
        return APP.apiBase + path;
      }

      function publicBase(publicKey, path) {
        return base('/public/embed/' + encodeURIComponent(publicKey) + path);
      }

      function statusFallback(status) {
        if (status === 0 || status === -1) {
          return '无法连接服务器，请确认服务已启动。';
        }
        if (status === 400) {
          return '请求参数有误，请检查后重试。';
        }
        if (status === 401) {
          return '登录状态已过期，请重新登录。';
        }
        if (status === 403) {
          return '没有权限执行该操作。';
        }
        if (status === 404) {
          return '请求的资源不存在。';
        }
        if (status === 409) {
          return '操作冲突，请刷新后重试。';
        }
        if (status === 413) {
          return '上传内容超过服务器限制。';
        }
        if (status === 422) {
          return '提交的内容无法处理。';
        }
        if (status === 429) {
          return '请求过于频繁，请稍后再试。';
        }
        if (status >= 500) {
          return '服务器暂时不可用，请稍后重试。';
        }
        return '请求失败，请稍后重试。';
      }

      function errorInfo(rejection) {
        var status = rejection && typeof rejection.status === 'number' ? rejection.status : 0;
        var data = rejection ? rejection.data : null;
        var info = {
          status: status,
          code: '',
          title: '',
          detail: '',
          message: statusFallback(status)
        };

        if (data && typeof data === 'object' && !angular.isArray(data)) {
          // RFC 7807 application/problem+json
          info.code = typeof data.code === 'string' ? data.code : '';
          info.title = typeof data.title === 'string' ? data.title : '';
          info.detail = typeof data.detail === 'string' ? data.detail : '';
          info.message = CODE_MESSAGES[info.code] || info.detail || info.title || statusFallback(status);
        } else if (typeof data === 'string' && data) {
          // Fall back gracefully when a proxy returns HTML instead of problem+json.
          var text = data.replace(/\s+/g, ' ').trim();
          if (text && text.charAt(0) !== '<' && text.length <= 300) {
            info.message = text;
          }
        }

        return info;
      }

      var api = {
        errorInfo: errorInfo,

        describeError: function (rejection, fallback) {
          var info = errorInfo(rejection);
          return info.message || fallback || statusFallback(info.status);
        },

        /* ---- Auth ---- */

        login: function (credentials) {
          return $http.post(base('/auth/login'), credentials);
        },

        me: function () {
          return $http.get(base('/auth/me'));
        },

        /* ---- Documents ---- */

        listDocuments: function (options) {
          options = options || {};
          var params = {
            page: angular.isNumber(options.page) ? options.page : 0,
            size: options.size || 20
          };
          if (options.status) {
            params.status = options.status;
          }
          if (options.q) {
            params.q = options.q;
          }
          return $http.get(base('/documents'), { params: params });
        },

        uploadDocuments: function (files, onProgress) {
          var form = new FormData();
          angular.forEach(files, function (file) {
            form.append('files', file, file.name);
          });
          return $http.post(base('/documents'), form, {
            transformRequest: angular.identity,
            headers: { 'Content-Type': undefined },
            uploadEventHandlers: {
              progress: function (event) {
                if (typeof onProgress === 'function') {
                  onProgress(event);
                }
              }
            }
          });
        },

        getDocument: function (id) {
          return $http.get(base('/documents/' + encodeURIComponent(id)));
        },

        deleteDocument: function (id) {
          return $http.delete(base('/documents/' + encodeURIComponent(id)));
        },

        learnDocuments: function (documentIds) {
          return $http.post(base('/documents/learn'), { documentIds: documentIds });
        },

        /* ---- Jobs ---- */

        listJobs: function (options) {
          options = options || {};
          return $http.get(base('/jobs'), {
            params: {
              page: angular.isNumber(options.page) ? options.page : 0,
              size: options.size || 20
            }
          });
        },

        getJob: function (id) {
          return $http.get(base('/jobs/' + encodeURIComponent(id)));
        },

        /* ---- Settings ---- */

        getSettings: function () {
          return $http.get(base('/settings'));
        },

        updateWidget: function (widget) {
          return $http.put(base('/settings/widget'), widget);
        },

        rotatePublicKey: function () {
          return $http.post(base('/settings/public-key/rotate'), {});
        },

        /* ---- Public widget API (same origin, no bearer token) ---- */

        getEmbedConfig: function (publicKey) {
          return $http.get(publicBase(publicKey, '/config'));
        },

        sendChat: function (publicKey, payload) {
          return $http.post(publicBase(publicKey, '/chat'), payload);
        },

        chatStreamUrl: function (publicKey) {
          return publicBase(publicKey, '/chat/stream');
        }
      };

      return api;
    }
  ]);

  /* ================================================================== *
   * AuthService: token + user/tenant storage and session rehydration.
   * ================================================================== */

  angular.module('chatBetterAdmin').factory('AuthService', ['$rootScope', '$window', '$q', 'ApiService', 'APP',
    function ($rootScope, $window, $q, ApiService, APP) {
      var state = readState();
      var sessionPromise = null;

      function readState() {
        try {
          var raw = $window.localStorage.getItem(APP.sessionKey);
          if (!raw) {
            return null;
          }
          var parsed = JSON.parse(raw);
          if (!parsed || !parsed.token) {
            return null;
          }
          return parsed;
        } catch (err) {
          return null;
        }
      }

      function persist() {
        try {
          if (state) {
            $window.localStorage.setItem(APP.sessionKey, JSON.stringify(state));
          } else {
            $window.localStorage.removeItem(APP.sessionKey);
          }
        } catch (err) {
          // Storage may be unavailable (private mode); the in-memory session
          // still works for the current tab.
        }
      }

      function isExpired() {
        if (!state || !state.expiresAt) {
          return false;
        }
        var expiresAt = Date.parse(state.expiresAt);
        return !isNaN(expiresAt) && expiresAt <= Date.now() + 5000;
      }

      function broadcast() {
        $rootScope.$broadcast('auth:changed');
      }

      function getToken() {
        if (!state) {
          return null;
        }
        if (isExpired()) {
          api.clearSession();
          return null;
        }
        return state.token || null;
      }

      function getCached() {
        return {
          user: state ? state.user || null : null,
          tenant: state ? state.tenant || null : null
        };
      }

      function applyMe(data) {
        if (!state) {
          return;
        }
        data = data || {};
        if (data.user) {
          state.user = data.user;
        }
        if (data.tenant) {
          state.tenant = data.tenant;
        }
        state.savedAt = new Date().toISOString();
        persist();
        broadcast();
      }

      var api = {
        getToken: getToken,

        isAuthenticated: function () {
          return !!getToken();
        },

        getUser: function () {
          return state ? state.user || null : null;
        },

        getTenant: function () {
          return state ? state.tenant || null : null;
        },

        setSession: function (data) {
          state = {
            token: data.token || null,
            expiresAt: data.expiresAt || null,
            user: data.user || null,
            tenant: data.tenant || null,
            savedAt: new Date().toISOString()
          };
          sessionPromise = null;
          persist();
          broadcast();
          return state;
        },

        updateTenant: function (patch) {
          if (!state || !state.tenant) {
            return;
          }
          angular.extend(state.tenant, patch || {});
          persist();
          broadcast();
        },

        clearSession: function () {
          state = null;
          sessionPromise = null;
          persist();
          broadcast();
        },

        login: function (credentials) {
          return ApiService.login(credentials).then(function (response) {
            api.setSession(response.data || {});
            return getCached();
          });
        },

        /**
         * Calls GET /auth/me once and refreshes the cached user/tenant.
         * Transient failures fall back to cached data so the console can still
         * render; 401s are rejected and handled by the interceptor/guard.
         */
        ensureSession: function () {
          if (!getToken()) {
            return $q.reject({ status: 401, data: { code: 'UNAUTHORIZED' } });
          }
          if (sessionPromise) {
            return sessionPromise;
          }
          sessionPromise = ApiService.me().then(function (response) {
            applyMe(response.data || {});
            return getCached();
          }, function (rejection) {
            sessionPromise = null;
            if (rejection && rejection.status === 401) {
              return $q.reject(rejection);
            }
            return getCached();
          });
          return sessionPromise;
        },

        bootstrap: function () {
          if (!getToken()) {
            return;
          }
          api.ensureSession().catch(angular.noop);
        },

        logout: function () {
          api.clearSession();
        }
      };

      return api;
    }
  ]);
}());
