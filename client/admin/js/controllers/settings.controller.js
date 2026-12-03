/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('SettingsController',
    ['$scope', '$window', '$document', '$timeout', 'ApiService', 'AuthService', 'UiService',
      function ($scope, $window, $document, $timeout, ApiService, AuthService, UiService) {
        var vm = this;
        var destroyed = false;
        var savedSnapshot = null;

        vm.loading = true;
        vm.error = '';
        vm.saveError = '';
        vm.saving = false;
        vm.rotating = false;
        vm.savedOnce = false;
        vm.settings = null;
        vm.tenant = {};
        vm.ai = {};
        vm.widget = null;
        vm.publicKey = '';
        vm.origin = $window.location.origin ||
          ($window.location.protocol + '//' + $window.location.host);
        vm.embedSnippet = '';
        vm.originsText = '';
        vm.colorText = '#4f46e5';
        vm.errors = {};
        vm.hasWildcard = false;
        vm.previewInk = '#ffffff';
        vm.colors = ['#4f46e5', '#0f766e', '#b45309', '#be123c', '#1d4ed8', '#7c3aed'];

        function normalizeColor(value) {
          if (typeof value !== 'string') {
            return '';
          }
          return /^#[0-9a-fA-F]{6}$/.test(value) ? value.toLowerCase() : '';
        }

        function inkFor(value) {
          var color = normalizeColor(value) || '#4f46e5';
          var r = parseInt(color.slice(1, 3), 16);
          var g = parseInt(color.slice(3, 5), 16);
          var b = parseInt(color.slice(5, 7), 16);
          var luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255;
          return luminance > 0.62 ? '#111827' : '#ffffff';
        }

        function normalizeOrigins(value) {
          var output = [];
          if (!angular.isArray(value)) {
            return output;
          }
          angular.forEach(value, function (entry) {
            if (typeof entry === 'string' && entry.trim()) {
              output.push(entry.trim());
            }
          });
          return output;
        }

        function normalizeWidget(raw) {
          raw = raw || {};
          return {
            title: raw.title || 'ChatBetter 助手',
            welcomeMessage: raw.welcomeMessage || '你好！我可以基于知识库回答你的问题。',
            primaryColor: normalizeColor(raw.primaryColor) || '#4f46e5',
            position: raw.position === 'BOTTOM_LEFT' ? 'BOTTOM_LEFT' : 'BOTTOM_RIGHT',
            allowedOrigins: normalizeOrigins(raw.allowedOrigins)
          };
        }

        function syncTextFields() {
          vm.colorText = vm.widget.primaryColor;
          vm.originsText = vm.widget.allowedOrigins.join('\n');
          vm.previewInk = inkFor(vm.widget.primaryColor);
          updateWarnings();
        }

        function snapshot() {
          return {
            title: vm.widget.title,
            welcomeMessage: vm.widget.welcomeMessage,
            primaryColor: vm.widget.primaryColor,
            position: vm.widget.position,
            origins: vm.widget.allowedOrigins.join('\n')
          };
        }

        function buildSnippet() {
          var origin = vm.origin || '';
          var key = vm.publicKey || 'YOUR_PUBLIC_KEY';
          vm.embedSnippet = '<script src="' + origin + '/embed/chat.js" data-key="' +
            key + '" data-api="' + origin + '" defer></' + 'script>';
        }

        function updateWarnings() {
          vm.hasWildcard = vm.widget && angular.isArray(vm.widget.allowedOrigins) &&
            vm.widget.allowedOrigins.indexOf('*') !== -1;
        }

        function splitLines(text) {
          var seen = {};
          var output = [];
          angular.forEach((text || '').split(/\r?\n/), function (line) {
            var value = line.trim();
            if (value && !seen[value]) {
              seen[value] = true;
              output.push(value);
            }
          });
          return output;
        }

        function originsError() {
          var origins = vm.widget.allowedOrigins || [];
          var invalid = [];
          angular.forEach(origins, function (origin, index) {
            if (origin === '*') {
              return;
            }
            if (!/^https?:\/\/[^\s]+$/i.test(origin)) {
              invalid.push(index + 1);
            }
          });
          if (invalid.length) {
            return '第 ' + invalid.join('、') + ' 行不是有效的来源地址，需以 http:// 或 https:// 开头，或单独填写 *。';
          }
          return '';
        }

        vm.load = function () {
          vm.loading = true;
          vm.error = '';

          return ApiService.getSettings().then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            vm.settings = payload;
            vm.tenant = payload.tenant || {};
            vm.ai = payload.ai || {};
            vm.publicKey = vm.tenant.publicKey || (AuthService.getTenant() || {}).publicKey || '';
            vm.widget = normalizeWidget(payload.widget);
            vm.errors = {};
            vm.saveError = '';
            vm.savedOnce = false;
            savedSnapshot = snapshot();
            syncTextFields();
            buildSnippet();
          }).catch(function (rejection) {
            if (!destroyed) {
              vm.error = ApiService.describeError(rejection);
            }
          }).finally(function () {
            if (!destroyed) {
              vm.loading = false;
            }
          });
        };

        vm.onColorPick = function () {
          vm.widget.primaryColor = normalizeColor(vm.widget.primaryColor) || '#4f46e5';
          vm.colorText = vm.widget.primaryColor;
          vm.previewInk = inkFor(vm.widget.primaryColor);
          vm.errors.primaryColor = '';
        };

        vm.onColorText = function () {
          var value = (vm.colorText || '').trim();
          if (/^#[0-9a-fA-F]{6}$/.test(value)) {
            vm.widget.primaryColor = value.toLowerCase();
            vm.previewInk = inkFor(vm.widget.primaryColor);
            vm.errors.primaryColor = '';
          } else {
            vm.errors.primaryColor = '请输入 #RRGGBB 格式的颜色值，例如 #4f46e5。';
          }
        };

        vm.setColor = function (color) {
          vm.widget.primaryColor = color;
          vm.colorText = color;
          vm.errors.primaryColor = '';
          vm.previewInk = inkFor(color);
        };

        vm.onOriginsChange = function () {
          vm.widget.allowedOrigins = splitLines(vm.originsText);
          updateWarnings();
          vm.errors.origins = originsError();
        };

        vm.parseOrigins = function () {
          vm.widget.allowedOrigins = splitLines(vm.originsText);
          updateWarnings();
        };

        vm.validate = function () {
          var errors = {};
          var title = (vm.widget.title || '').trim();
          var welcome = (vm.widget.welcomeMessage || '').trim();

          if (!title) {
            errors.title = '请填写组件标题。';
          } else if (title.length > 120) {
            errors.title = '标题不能超过 120 个字符。';
          }

          if (!welcome) {
            errors.welcomeMessage = '请填写欢迎语。';
          } else if (welcome.length > 1000) {
            errors.welcomeMessage = '欢迎语不能超过 1000 个字符。';
          }

          if (!/^#[0-9a-fA-F]{6}$/.test(vm.widget.primaryColor || '')) {
            errors.primaryColor = '请输入 #RRGGBB 格式的颜色值。';
          }

          if (vm.widget.position !== 'BOTTOM_RIGHT' && vm.widget.position !== 'BOTTOM_LEFT') {
            errors.position = '请选择挂件位置。';
          }

          var originProblem = originsError();
          if (originProblem) {
            errors.origins = originProblem;
          }

          vm.errors = errors;
          return Object.keys(errors).length === 0;
        };

        vm.isDirty = function () {
          if (!savedSnapshot || !vm.widget) {
            return false;
          }
          return savedSnapshot.title !== vm.widget.title ||
            savedSnapshot.welcomeMessage !== vm.widget.welcomeMessage ||
            savedSnapshot.primaryColor !== vm.widget.primaryColor ||
            savedSnapshot.position !== vm.widget.position ||
            savedSnapshot.origins !== vm.widget.allowedOrigins.join('\n');
        };

        vm.save = function () {
          if (vm.saving) {
            return;
          }
          vm.parseOrigins();
          vm.saveError = '';

          if (!vm.validate()) {
            UiService.error('请先修正表单中的问题。');
            return;
          }

          var payload = {
            title: vm.widget.title.trim(),
            welcomeMessage: vm.widget.welcomeMessage.trim(),
            primaryColor: vm.widget.primaryColor.toLowerCase(),
            position: vm.widget.position,
            allowedOrigins: vm.widget.allowedOrigins.slice()
          };

          vm.saving = true;
          ApiService.updateWidget(payload).then(function (response) {
            if (destroyed) {
              return;
            }
            var updated = response && response.data && response.data.widget
              ? response.data.widget
              : payload;
            vm.widget = normalizeWidget(updated);
            syncTextFields();
            savedSnapshot = snapshot();
            vm.savedOnce = true;
            vm.saveError = '';
            if (vm.settings) {
              vm.settings.widget = updated;
            }
            UiService.success('嵌入设置已保存。');
          }).catch(function (rejection) {
            if (!destroyed) {
              vm.saveError = ApiService.describeError(rejection);
              UiService.error(vm.saveError);
            }
          }).finally(function () {
            if (!destroyed) {
              vm.saving = false;
            }
          });
        };

        vm.reset = function () {
          if (!savedSnapshot) {
            return;
          }
          vm.widget = normalizeWidget({
            title: savedSnapshot.title,
            welcomeMessage: savedSnapshot.welcomeMessage,
            primaryColor: savedSnapshot.primaryColor,
            position: savedSnapshot.position,
            allowedOrigins: splitLines(savedSnapshot.origins)
          });
          vm.errors = {};
          vm.saveError = '';
          syncTextFields();
        };

        /* ---------------------------------------------------------------- *
         * Clipboard
         * ---------------------------------------------------------------- */

        function legacyCopy(text) {
          var doc = $document[0];
          try {
            var textarea = doc.createElement('textarea');
            textarea.value = text;
            textarea.setAttribute('readonly', '');
            textarea.style.position = 'fixed';
            textarea.style.top = '-1000px';
            textarea.style.opacity = '0';
            doc.body.appendChild(textarea);
            textarea.select();
            var copied = doc.execCommand('copy');
            doc.body.removeChild(textarea);
            return copied;
          } catch (err) {
            return false;
          }
        }

        function copyText(text, label) {
          if (!text) {
            return;
          }
          function finish(ok) {
            $scope.$applyAsync(function () {
              if (destroyed) {
                return;
              }
              if (ok) {
                UiService.success(label + '已复制到剪贴板。');
              } else {
                UiService.error('复制失败，请手动选择文本复制。');
              }
            });
          }

          if ($window.navigator && $window.navigator.clipboard && $window.navigator.clipboard.writeText) {
            $window.navigator.clipboard.writeText(text).then(function () {
              finish(true);
            }, function () {
              finish(legacyCopy(text));
            });
          } else {
            finish(legacyCopy(text));
          }
        }

        vm.copyKey = function () {
          copyText(vm.publicKey, '公开密钥');
        };

        vm.copySnippet = function () {
          copyText(vm.embedSnippet, '嵌入代码');
        };

        vm.rotateKey = function () {
          if (vm.rotating) {
            return;
          }
          UiService.confirm({
            title: '轮换公开密钥？',
            message: '旧密钥会立即失效，所有使用旧密钥的嵌入代码将停止工作。',
            detail: '轮换后请立即更新网站上的 data-key，否则挂件无法继续调用聊天接口。',
            confirmText: '轮换密钥',
            danger: true
          }).then(function (confirmed) {
            if (!confirmed || destroyed) {
              return;
            }
            vm.rotating = true;
            ApiService.rotatePublicKey().then(function (response) {
              if (destroyed) {
                return;
              }
              var key = response && response.data ? response.data.publicKey : '';
              if (!key) {
                UiService.error('服务器未返回新的公开密钥，请重试。');
                return;
              }
              vm.publicKey = key;
              vm.tenant.publicKey = key;
              AuthService.updateTenant({ publicKey: key });
              buildSnippet();
              UiService.success('公开密钥已轮换，请更新嵌入代码。');
            }).catch(function (rejection) {
              if (!destroyed) {
                UiService.error(ApiService.describeError(rejection));
              }
            }).finally(function () {
              if (!destroyed) {
                vm.rotating = false;
              }
            });
          });
        };

        $scope.$watch(function () {
          return vm.widget ? vm.widget.primaryColor : '';
        }, function (value) {
          if (value) {
            vm.previewInk = inkFor(value);
          }
        });

        $scope.$on('$destroy', function () {
          destroyed = true;
        });

        $timeout(angular.noop, 0);

        vm.load();
      }
    ]);
}());
