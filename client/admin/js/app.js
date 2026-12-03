/* global angular: false */
(function () {
  'use strict';

  var app = angular.module('chatBetterAdmin', ['ngRoute']);

  /* ------------------------------------------------------------------ *
   * Constants
   * ------------------------------------------------------------------ */

  app.constant('APP', {
    name: 'ChatBetter',
    apiBase: '/api/v1',
    sessionKey: 'chatBetterAdmin.session.v1',
    visitorKey: 'chatBetterAdmin.visitor.v1',
    maxUploadBytes: 30 * 1024 * 1024,
    maxFilesPerRequest: 20,
    maxLearnBatch: 50,
    maxMessageLength: 2000,
    acceptedExtensions: ['pdf', 'doc', 'docx', 'txt', 'md'],
    userAgent: 'chatBetterAdmin'
  });

  app.constant('DOC_STATUS', {
    UPLOADED: { label: '待学习', tone: 'muted' },
    PROCESSING: { label: '处理中', tone: 'warning' },
    READY: { label: '已就绪', tone: 'success' },
    FAILED: { label: '失败', tone: 'danger' }
  });

  app.constant('JOB_STATUS', {
    QUEUED: { label: '排队中', tone: 'muted' },
    RUNNING: { label: '处理中', tone: 'warning' },
    COMPLETED: { label: '已完成', tone: 'success' },
    PARTIAL: { label: '部分成功', tone: 'warning' },
    FAILED: { label: '失败', tone: 'danger' }
  });

  app.constant('ROLE_LABELS', {
    OWNER: '所有者',
    ADMIN: '管理员',
    MEMBER: '成员',
    VIEWER: '只读成员'
  });

  /* ------------------------------------------------------------------ *
   * Auth interceptor (minification-safe annotations)
   * ------------------------------------------------------------------ */

  app.factory('authInterceptor', ['$q', '$injector', 'APP',
    function ($q, $injector, APP) {
      function isApiRequest(url) {
        return typeof url === 'string' && url.indexOf(APP.apiBase) === 0;
      }

      function isPublicRequest(url) {
        return typeof url === 'string' && url.indexOf('/public/') !== -1;
      }

      function isLoginRequest(url) {
        return typeof url === 'string' && /\/auth\/login$/.test(url);
      }

      return {
        request: function (config) {
          if (isApiRequest(config.url) && !isPublicRequest(config.url)) {
            var token = $injector.get('AuthService').getToken();
            if (token) {
              config.headers = config.headers || {};
              config.headers.Authorization = 'Bearer ' + token;
            }
          }
          return config;
        },

        responseError: function (rejection) {
          var status = rejection ? rejection.status : 0;
          var url = rejection && rejection.config ? rejection.config.url : '';

          if (status === 401 && isApiRequest(url) && !isPublicRequest(url) && !isLoginRequest(url)) {
            var auth = $injector.get('AuthService');
            var $location = $injector.get('$location');
            var $rootScope = $injector.get('$rootScope');
            var wasAuthenticated = !!auth.getToken();

            auth.clearSession();
            if (wasAuthenticated) {
              $injector.get('UiService').error('登录状态已过期，请重新登录。');
            }
            if ($location.path() !== '/login') {
              $rootScope.returnTo = $location.path();
              $location.path('/login');
            }
          }
          return $q.reject(rejection);
        }
      };
    }
  ]);

  /* ------------------------------------------------------------------ *
   * Routes
   * ------------------------------------------------------------------ */

  app.config(['$routeProvider', '$locationProvider', '$httpProvider',
    function ($routeProvider, $locationProvider, $httpProvider) {
      $locationProvider.hashPrefix('');

      $httpProvider.interceptors.push('authInterceptor');

      var sessionResolve = {
        session: ['AuthService', function (AuthService) {
          return AuthService.ensureSession();
        }]
      };

      $routeProvider
        .when('/login', {
          templateUrl: 'tpl/login.html',
          controller: 'LoginController',
          controllerAs: 'vm'
        })
        .when('/dashboard', {
          templateUrl: 'tpl/dashboard.html',
          controller: 'DashboardController',
          controllerAs: 'vm',
          resolve: sessionResolve
        })
        .when('/documents', {
          templateUrl: 'tpl/documents.html',
          controller: 'DocumentsController',
          controllerAs: 'vm',
          resolve: sessionResolve
        })
        .when('/documents/:id', {
          templateUrl: 'tpl/document-detail.html',
          controller: 'DocumentDetailController',
          controllerAs: 'vm',
          resolve: sessionResolve
        })
        .when('/playground', {
          templateUrl: 'tpl/playground.html',
          controller: 'PlaygroundController',
          controllerAs: 'vm',
          resolve: sessionResolve
        })
        .when('/settings', {
          templateUrl: 'tpl/settings.html',
          controller: 'SettingsController',
          controllerAs: 'vm',
          resolve: sessionResolve
        })
        .otherwise({ redirectTo: '/dashboard' });
    }
  ]);

  /* ------------------------------------------------------------------ *
   * Run block: auth guard, session rehydration, route error handling
   * ------------------------------------------------------------------ */

  app.run(['$rootScope', '$location', 'AuthService', 'ApiService', 'UiService',
    function ($rootScope, $location, AuthService, ApiService, UiService) {
      $rootScope.$on('$routeChangeStart', function (event) {
        var path = $location.path();
        var requiresAuth = path !== '/login';
        var authenticated = AuthService.isAuthenticated();

        if (requiresAuth && !authenticated) {
          event.preventDefault();
          if (path && path !== '/' && path !== '') {
            $rootScope.returnTo = path;
          }
          $location.path('/login');
          return;
        }

        if (!requiresAuth && authenticated) {
          event.preventDefault();
          $location.path('/dashboard');
        }
      });

      $rootScope.$on('$routeChangeError', function (event, current, previous, rejection) {
        if (rejection && rejection.status === 401) {
          if ($location.path() !== '/login') {
            $location.path('/login');
          }
          return;
        }
        UiService.error(ApiService.describeError(rejection, '页面加载失败，请重试。'));
      });

      // Rehydrate the session (user + tenant) from /auth/me before the first
      // protected view renders. Resolves fall back to cached data on transient
      // network errors; a 401 is handled by the auth interceptor.
      if (AuthService.isAuthenticated()) {
        AuthService.bootstrap();
      }
    }
  ]);

  /* ------------------------------------------------------------------ *
   * Filters
   * ------------------------------------------------------------------ */

  app.filter('statusLabel', ['DOC_STATUS', 'JOB_STATUS',
    function (DOC_STATUS, JOB_STATUS) {
      return function (value, kind) {
        var map = kind === 'job' ? JOB_STATUS : DOC_STATUS;
        return map[value] ? map[value].label : (value || '未知');
      };
    }
  ]);

  app.filter('statusTone', ['DOC_STATUS', 'JOB_STATUS',
    function (DOC_STATUS, JOB_STATUS) {
      return function (value, kind) {
        var map = kind === 'job' ? JOB_STATUS : DOC_STATUS;
        return map[value] ? map[value].tone : 'muted';
      };
    }
  ]);

  app.filter('fileExt', function () {
    return function (value) {
      var name = (value || '').toString();
      var dot = name.lastIndexOf('.');
      var ext = dot >= 0 ? name.slice(dot + 1) : '';
      ext = ext.replace(/[^a-zA-Z0-9]/g, '').toLowerCase();
      if (!ext) {
        return 'file';
      }
      return ext.length > 4 ? ext.slice(0, 4) : ext;
    };
  });

  app.filter('fileSize', function () {
    return function (value) {
      var bytes = Number(value);
      if (!isFinite(bytes) || bytes < 0) {
        return '—';
      }
      if (bytes < 1024) {
        return bytes + ' B';
      }
      var kb = bytes / 1024;
      if (kb < 1024) {
        return kb.toFixed(kb < 10 ? 1 : 0) + ' KB';
      }
      var mb = kb / 1024;
      if (mb < 1024) {
        return mb.toFixed(mb < 10 ? 1 : 0) + ' MB';
      }
      return (mb / 1024).toFixed(1) + ' GB';
    };
  });

  app.filter('dateTime', function () {
    function pad(n) {
      return n < 10 ? '0' + n : '' + n;
    }
    return function (value) {
      if (!value) {
        return '—';
      }
      var date = new Date(value);
      if (isNaN(date.getTime())) {
        return '—';
      }
      return date.getFullYear() + '/' + pad(date.getMonth() + 1) + '/' + pad(date.getDate()) +
        ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes());
    };
  });

  app.filter('shortId', function () {
    return function (value) {
      var text = (value || '').toString();
      if (!text) {
        return '—';
      }
      return text.length > 8 ? text.slice(0, 8) : text;
    };
  });

  /* ------------------------------------------------------------------ *
   * Directives: file drop + file select (no extra DOM libraries)
   * ------------------------------------------------------------------ */

  app.directive('cbFileDrop', ['$parse', function ($parse) {
    return {
      restrict: 'A',
      link: function (scope, element, attrs) {
        var onDrop = $parse(attrs.cbFileDrop);
        var isDisabled = $parse(attrs.cbFileDropDisabled);
        var depth = 0;

        function disabled() {
          return !!isDisabled(scope);
        }

        function onDragEnter(event) {
          event.preventDefault();
          event.stopPropagation();
          if (disabled()) {
            return;
          }
          depth += 1;
          element.addClass('is-dragover');
        }

        function onDragOver(event) {
          event.preventDefault();
          event.stopPropagation();
          if (event.dataTransfer) {
            event.dataTransfer.dropEffect = disabled() ? 'none' : 'copy';
          }
        }

        function onDragLeave(event) {
          event.preventDefault();
          event.stopPropagation();
          depth -= 1;
          if (depth <= 0) {
            depth = 0;
            element.removeClass('is-dragover');
          }
        }

        function handleDrop(event) {
          event.preventDefault();
          event.stopPropagation();
          depth = 0;
          element.removeClass('is-dragover');
          if (disabled()) {
            return;
          }
          var transfer = event.dataTransfer;
          if (!transfer || !transfer.files || !transfer.files.length) {
            return;
          }
          var files = Array.prototype.slice.call(transfer.files);
          scope.$applyAsync(function () {
            onDrop(scope, { files: files });
          });
        }

        element.on('dragenter', onDragEnter);
        element.on('dragover', onDragOver);
        element.on('dragleave', onDragLeave);
        element.on('drop', handleDrop);

        scope.$on('$destroy', function () {
          element.off('dragenter', onDragEnter);
          element.off('dragover', onDragOver);
          element.off('dragleave', onDragLeave);
          element.off('drop', handleDrop);
        });
      }
    };
  }]);

  app.directive('cbFileSelect', ['$parse', function ($parse) {
    return {
      restrict: 'A',
      link: function (scope, element, attrs) {
        var onSelect = $parse(attrs.cbFileSelect);
        var input = element[0];

        function handleChange() {
          if (!input.files || !input.files.length) {
            return;
          }
          var files = Array.prototype.slice.call(input.files);
          scope.$applyAsync(function () {
            onSelect(scope, { files: files });
            input.value = '';
          });
        }

        element.on('change', handleChange);
        scope.$on('$destroy', function () {
          element.off('change', handleChange);
        });
      }
    };
  }]);

  /* ------------------------------------------------------------------ *
   * Keep template URLs in the $templateCache from inline <script> blocks
   * (informational only; routes above use those ids directly).
   * ------------------------------------------------------------------ */

  app.constant('TEMPLATES', {
    login: 'tpl/login.html',
    dashboard: 'tpl/dashboard.html',
    documents: 'tpl/documents.html',
    documentDetail: 'tpl/document-detail.html',
    playground: 'tpl/playground.html',
    settings: 'tpl/settings.html'
  });
}());
