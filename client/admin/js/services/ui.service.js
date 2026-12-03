/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').factory('UiService', ['$q', '$timeout', '$document', '$rootScope',
    function ($q, $timeout, $document, $rootScope) {
      var toasts = [];
      var timers = {};
      var sequence = 0;
      var pendingConfirm = null;
      var lastFocused = null;

      var confirmState = {
        open: false,
        title: '确认操作',
        message: '',
        detail: '',
        confirmText: '确认',
        cancelText: '取消',
        danger: false
      };

      function safeBodyClass(add) {
        var body = $document[0].body;
        if (!body || !body.classList) {
          return;
        }
        if (add) {
          body.classList.add('has-modal');
        } else {
          body.classList.remove('has-modal');
        }
      }

      function removeToast(id) {
        var index = -1;
        var i;
        for (i = 0; i < toasts.length; i += 1) {
          if (toasts[i].id === id) {
            index = i;
            break;
          }
        }
        if (index !== -1) {
          toasts.splice(index, 1);
        }
        if (timers[id]) {
          $timeout.cancel(timers[id]);
          delete timers[id];
        }
      }

      function push(type, message, title, duration) {
        if (!message) {
          return null;
        }
        var id = sequence + 1;
        sequence = id;

        var toast = {
          id: id,
          type: type,
          title: title || '',
          message: message
        };
        toasts.push(toast);

        while (toasts.length > 4) {
          removeToast(toasts[0].id);
        }

        var timeout = angular.isNumber(duration) ? duration : (type === 'error' ? 6500 : 4200);
        timers[id] = $timeout(function () {
          removeToast(id);
        }, timeout);

        return id;
      }

      function closeConfirm(result) {
        if (!confirmState.open) {
          return;
        }
        confirmState.open = false;
        safeBodyClass(false);

        var deferred = pendingConfirm;
        pendingConfirm = null;

        if (lastFocused && typeof lastFocused.focus === 'function') {
          try {
            lastFocused.focus();
          } catch (err) {
            // Element may no longer be focusable.
          }
        }
        lastFocused = null;

        if (deferred) {
          deferred.resolve(!!result);
        }
      }

      function openConfirm(options) {
        options = options || {};

        if (pendingConfirm) {
          closeConfirm(false);
        }

        confirmState.title = options.title || '确认操作';
        confirmState.message = options.message || '确定要继续吗？';
        confirmState.detail = options.detail || '';
        confirmState.confirmText = options.confirmText || '确认';
        confirmState.cancelText = options.cancelText || '取消';
        confirmState.danger = !!options.danger;
        confirmState.open = true;

        var doc = $document[0];
        lastFocused = doc.activeElement || null;
        safeBodyClass(true);

        pendingConfirm = $q.defer();

        $timeout(function () {
          var accept = doc.getElementById('cb-modal-accept');
          if (accept && typeof accept.focus === 'function') {
            accept.focus();
          }
        }, 40);

        return pendingConfirm.promise;
      }

      function onKeydown(event) {
        var key = event.keyCode || event.which;
        if (key === 27 && confirmState.open) {
          event.preventDefault();
          $rootScope.$applyAsync(function () {
            closeConfirm(false);
          });
        }
      }

      $document.on('keydown', onKeydown);

      return {
        toasts: toasts,
        confirmState: confirmState,

        success: function (message, title) {
          return push('success', message, title);
        },

        error: function (message, title) {
          return push('error', message, title);
        },

        info: function (message, title) {
          return push('info', message, title);
        },

        warn: function (message, title) {
          return push('warning', message, title);
        },

        dismiss: function (id) {
          removeToast(id);
        },

        confirm: function (options) {
          return openConfirm(options);
        },

        resolveConfirm: function (result) {
          closeConfirm(result);
        },

        backdropClick: function (event) {
          if (event && event.target === event.currentTarget) {
            closeConfirm(false);
          }
        },

        closeConfirm: function () {
          closeConfirm(false);
        }
      };
    }
  ]);
}());
