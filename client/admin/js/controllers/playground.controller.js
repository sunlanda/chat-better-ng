/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('PlaygroundController',
    ['$scope', '$window', '$document', '$timeout', 'APP', 'ApiService', 'AuthService', 'UiService',
      function ($scope, $window, $document, $timeout, APP, ApiService, AuthService, UiService) {
        var vm = this;
        var destroyed = false;
        var messageSequence = 0;

        var DEFAULT_WELCOME = '你好！我是这个知识库的助手，问我任何与文档相关的问题吧。';
        var DEFAULT_SUGGESTIONS = [
          '这个知识库能回答哪些问题？',
          '请介绍产品的核心功能。',
          '如何快速开始使用？'
        ];

        vm.loading = true;
        vm.error = '';
        vm.publicKey = '';
        vm.maskedKey = '';
        vm.widget = {
          title: 'ChatBetter 助手',
          welcomeMessage: DEFAULT_WELCOME,
          primaryColor: '#4f46e5',
          position: 'BOTTOM_RIGHT'
        };
        vm.previewInk = '#ffffff';
        vm.suggestions = DEFAULT_SUGGESTIONS.slice();

        vm.messages = [];
        vm.input = '';
        vm.streaming = false;
        vm.typing = false;
        vm.stopped = false;
        vm.sessionId = null;
        vm.lastElapsed = null;
        vm.abortController = null;
        vm.visitorId = loadVisitorId();

        function loadVisitorId() {
          try {
            var saved = $window.localStorage.getItem(APP.visitorKey);
            if (saved) {
              return saved;
            }
          } catch (err) {
            // Storage unavailable.
          }
          var generated = 'v-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10);
          try {
            $window.localStorage.setItem(APP.visitorKey, generated);
          } catch (err2) {
            // Non-fatal: the id is stable for this page session.
          }
          return generated;
        }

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

        function maskKey(key) {
          if (!key) {
            return '';
          }
          if (key.length <= 14) {
            return key;
          }
          return key.slice(0, 10) + '…' + key.slice(-4);
        }

        function newMessageId() {
          messageSequence += 1;
          return 'm' + messageSequence;
        }

        function lastAssistant() {
          var i;
          for (i = vm.messages.length - 1; i >= 0; i -= 1) {
            if (vm.messages[i].role === 'assistant') {
              return vm.messages[i];
            }
          }
          return null;
        }

        /* ---------------------------------------------------------------- *
         * Loading configuration
         * ---------------------------------------------------------------- */

        vm.load = function () {
          vm.loading = true;
          vm.error = '';

          return ApiService.getSettings().then(function (response) {
            if (destroyed) {
              return null;
            }
            var payload = response.data || {};
            var widget = payload.widget || {};
            var tenant = payload.tenant || AuthService.getTenant() || {};

            vm.publicKey = tenant.publicKey || (AuthService.getTenant() || {}).publicKey || '';
            vm.maskedKey = maskKey(vm.publicKey);
            vm.widget = {
              title: widget.title || 'ChatBetter 助手',
              welcomeMessage: widget.welcomeMessage || DEFAULT_WELCOME,
              primaryColor: normalizeColor(widget.primaryColor) || '#4f46e5',
              position: widget.position === 'BOTTOM_LEFT' ? 'BOTTOM_LEFT' : 'BOTTOM_RIGHT'
            };
            vm.previewInk = inkFor(vm.widget.primaryColor);
            vm.suggestions = DEFAULT_SUGGESTIONS.slice();

            if (!vm.publicKey) {
              return null;
            }

            return ApiService.getEmbedConfig(vm.publicKey).then(function (configResponse) {
              if (destroyed) {
                return;
              }
              var config = configResponse.data || {};
              vm.widget.title = config.title || vm.widget.title;
              vm.widget.welcomeMessage = config.welcomeMessage || vm.widget.welcomeMessage;
              vm.widget.primaryColor = normalizeColor(config.primaryColor) || vm.widget.primaryColor;
              vm.widget.position = config.position === 'BOTTOM_LEFT' ? 'BOTTOM_LEFT' : vm.widget.position;
              if (angular.isArray(config.suggestions) && config.suggestions.length) {
                vm.suggestions = config.suggestions.slice(0, 6);
              }
              vm.previewInk = inkFor(vm.widget.primaryColor);
            }, function () {
              // The public config endpoint is optional for the playground; keep
              // the admin settings values and default starters.
              vm.suggestions = DEFAULT_SUGGESTIONS.slice();
            });
          }).catch(function (rejection) {
            if (!destroyed) {
              vm.error = ApiService.describeError(rejection);
            }
          }).finally(function () {
            if (destroyed) {
              return;
            }
            vm.loading = false;
            if (!vm.error) {
              vm.resetConversation();
            }
          });
        };

        vm.resetConversation = function () {
          vm.messages = [];
          vm.sessionId = null;
          vm.lastElapsed = null;
          vm.typing = false;
          vm.streaming = false;
          vm.stopped = false;
          if (vm.widget.welcomeMessage) {
            vm.messages.push({
              id: newMessageId(),
              role: 'assistant',
              text: vm.widget.welcomeMessage,
              sources: [],
              pending: false,
              welcome: true,
              error: ''
            });
          }
        };

        /* ---------------------------------------------------------------- *
         * Sending messages
         * ---------------------------------------------------------------- */

        vm.trimmedInput = function () {
          return (vm.input || '').trim();
        };

        vm.showSuggestions = function () {
          return !!vm.publicKey && !vm.streaming && !vm.loading && vm.messages.length <= 1;
        };

        vm.useSuggestion = function (question) {
          if (vm.streaming) {
            return;
          }
          vm.input = question;
          vm.send();
        };

        vm.onKeydown = function (event) {
          var key = event.keyCode || event.which;
          if (key !== 13 || event.shiftKey) {
            return;
          }
          if (event.isComposing || event.keyCode === 229) {
            return;
          }
          event.preventDefault();
          vm.send();
        };

        vm.send = function () {
          if (vm.streaming) {
            return;
          }
          if (!vm.publicKey) {
            UiService.warn('尚未获取公开密钥，请先前往嵌入设置确认。');
            return;
          }
          var text = vm.trimmedInput();
          if (!text) {
            return;
          }
          if (text.length > APP.maxMessageLength) {
            UiService.error('问题不能超过 ' + APP.maxMessageLength + ' 字。');
            return;
          }

          vm.messages.push({
            id: newMessageId(),
            role: 'user',
            text: text,
            sources: [],
            pending: false,
            error: ''
          });
          vm.input = '';
          vm.streamText(text);
        };

        vm.streamText = function (text) {
          var assistant = {
            id: newMessageId(),
            role: 'assistant',
            text: '',
            sources: [],
            pending: true,
            error: '',
            welcome: false,
            startedAt: Date.now()
          };
          vm.messages.push(assistant);

          vm.streaming = true;
          vm.typing = true;
          vm.stopped = false;
          vm.lastElapsed = null;
          vm.scroll();

          var payload = {
            message: text,
            sessionId: vm.sessionId || null,
            visitorId: vm.visitorId
          };

          if (typeof $window.fetch !== 'function') {
            vm.fallback(assistant, payload);
            return;
          }

          var controller = null;
          if (typeof $window.AbortController === 'function') {
            try {
              controller = new $window.AbortController();
            } catch (err) {
              controller = null;
            }
          }
          vm.abortController = controller;

          var options = {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              Accept: 'text/event-stream'
            },
            body: JSON.stringify(payload)
          };
          if (controller) {
            options.signal = controller.signal;
          }

          $window.fetch(ApiService.chatStreamUrl(vm.publicKey), options).then(function (response) {
            if (destroyed || vm.stopped) {
              return null;
            }
            if (!response || !response.ok) {
              throw { streamHttpError: true, status: response ? response.status : 0 };
            }
            if (!response.body || typeof response.body.getReader !== 'function') {
              throw { streamUnsupported: true };
            }

            var reader = response.body.getReader();
            var decoder = null;
            if (typeof $window.TextDecoder === 'function') {
              try {
                decoder = new $window.TextDecoder('utf-8');
              } catch (err) {
                decoder = null;
              }
            }
            var buffer = '';

            function pump() {
              if (destroyed || vm.stopped) {
                try {
                  reader.cancel();
                } catch (err) {
                  // Reader may already be closed.
                }
                return null;
              }
              if (assistant.error) {
                try {
                  reader.cancel();
                } catch (err2) {
                  // Reader may already be closed.
                }
                finishStream(assistant);
                return null;
              }
              return reader.read().then(function (result) {
                if (destroyed || vm.stopped) {
                  return null;
                }
                if (result.done) {
                  if (decoder) {
                    buffer += decoder.decode().replace(/\r/g, '');
                  }
                  buffer = consumeBuffer(assistant, buffer);
                  if (buffer.trim()) {
                    parseEventBlock(assistant, buffer);
                  }
                  finishStream(assistant);
                  return null;
                }
                var chunk;
                if (decoder) {
                  chunk = decoder.decode(result.value, { stream: true });
                } else {
                  chunk = String.fromCharCode.apply(null, result.value);
                }
                buffer += chunk.replace(/\r/g, '');
                buffer = consumeBuffer(assistant, buffer);
                return pump();
              });
            }

            return pump();
          }).catch(function (err) {
            if (destroyed) {
              return;
            }
            if (vm.stopped || (err && err.name === 'AbortError')) {
              finalizeStopped(assistant);
              return;
            }
            if (!assistant.text) {
              vm.fallback(assistant, payload);
            } else {
              failAssistant(assistant, '回答生成中断，请重试。');
            }
          });
        };

        function consumeBuffer(assistant, buffer) {
          var index;
          while ((index = buffer.indexOf('\n\n')) !== -1) {
            var block = buffer.slice(0, index);
            buffer = buffer.slice(index + 2);
            parseEventBlock(assistant, block);
          }
          return buffer;
        }

        function parseEventBlock(assistant, block) {
          var eventName = 'message';
          var dataLines = [];

          angular.forEach(block.split('\n'), function (line) {
            if (!line || line.charAt(0) === ':') {
              return;
            }
            var colon = line.indexOf(':');
            var field = colon === -1 ? line : line.slice(0, colon);
            var value = colon === -1 ? '' : line.slice(colon + 1);
            if (value.charAt(0) === ' ') {
              value = value.slice(1);
            }
            if (field === 'event') {
              eventName = value;
            } else if (field === 'data') {
              dataLines.push(value);
            }
          });

          if (!dataLines.length) {
            return;
          }

          var data;
          try {
            data = JSON.parse(dataLines.join('\n'));
          } catch (err) {
            return;
          }
          if (!data || typeof data !== 'object') {
            return;
          }
          handleSseEvent(assistant, eventName, data);
        }

        function handleSseEvent(assistant, eventName, data) {
          if (destroyed || vm.stopped) {
            return;
          }
          $scope.$applyAsync(function () {
            if (destroyed || vm.stopped) {
              return;
            }
            if (eventName === 'meta') {
              if (data.sessionId) {
                vm.sessionId = data.sessionId;
              }
              if (data.messageId) {
                assistant.messageId = data.messageId;
              }
            } else if (eventName === 'sources') {
              assistant.sources = angular.isArray(data.sources) ? data.sources : [];
            } else if (eventName === 'delta') {
              var chunk = typeof data.text === 'string' ? data.text
                : (typeof data.delta === 'string' ? data.delta : '');
              if (chunk) {
                assistant.text += chunk;
                assistant.pending = false;
                vm.typing = false;
                vm.scroll();
              }
            } else if (eventName === 'done') {
              assistant.pending = false;
              vm.typing = false;
              vm.lastElapsed = typeof data.elapsedMs === 'number'
                ? data.elapsedMs
                : Date.now() - (assistant.startedAt || Date.now());
            } else if (eventName === 'error') {
              assistant.pending = false;
              assistant.error = data.message || '生成回答时出错，请稍后重试。';
              vm.typing = false;
              vm.streaming = false;
            }
          });
        }

        function finishStream(assistant) {
          $scope.$applyAsync(function () {
            if (destroyed) {
              return;
            }
            assistant.pending = false;
            if (!assistant.text && !assistant.error && !assistant.stopped) {
              assistant.error = '未收到回答内容，请重试。';
            }
            if (vm.lastElapsed === null && !assistant.error) {
              vm.lastElapsed = Date.now() - (assistant.startedAt || Date.now());
            }
            vm.streaming = false;
            vm.typing = false;
            vm.abortController = null;
            vm.scroll();
          });
        }

        function failAssistant(assistant, message) {
          $scope.$applyAsync(function () {
            if (destroyed) {
              return;
            }
            assistant.pending = false;
            assistant.error = assistant.error || message || '回答生成失败，请稍后重试。';
            vm.streaming = false;
            vm.typing = false;
            vm.abortController = null;
            vm.scroll();
          });
        }

        function finalizeStopped(assistant) {
          $scope.$applyAsync(function () {
            if (destroyed) {
              return;
            }
            assistant.pending = false;
            assistant.stopped = true;
            vm.streaming = false;
            vm.typing = false;
            vm.abortController = null;
            vm.scroll();
          });
        }

        vm.fallback = function (assistant, payload) {
          if (destroyed || vm.stopped) {
            return;
          }
          ApiService.sendChat(vm.publicKey, payload).then(function (response) {
            if (destroyed || vm.stopped) {
              return;
            }
            var data = response.data || {};
            $scope.$applyAsync(function () {
              if (destroyed || vm.stopped) {
                return;
              }
              if (data.sessionId) {
                vm.sessionId = data.sessionId;
              }
              assistant.text = data.answer || '（服务端未返回回答内容）';
              assistant.sources = angular.isArray(data.sources) ? data.sources : [];
              assistant.pending = false;
              assistant.error = '';
              assistant.fallback = true;
              vm.lastElapsed = Date.now() - (assistant.startedAt || Date.now());
              vm.streaming = false;
              vm.typing = false;
              vm.abortController = null;
              vm.scroll();
            });
          }, function (rejection) {
            if (destroyed || vm.stopped) {
              return;
            }
            $scope.$applyAsync(function () {
              if (destroyed || vm.stopped) {
                return;
              }
              assistant.pending = false;
              assistant.error = ApiService.describeError(rejection);
              assistant.fallback = true;
              vm.streaming = false;
              vm.typing = false;
              vm.abortController = null;
              vm.scroll();
            });
          });
        };

        vm.stop = function () {
          if (!vm.streaming) {
            return;
          }
          vm.stopped = true;
          if (vm.abortController) {
            try {
              vm.abortController.abort();
            } catch (err) {
              // Ignore abort failures.
            }
          }
          vm.abortController = null;
          vm.streaming = false;
          vm.typing = false;

          var assistant = lastAssistant();
          if (assistant) {
            assistant.pending = false;
            assistant.stopped = true;
          }
          vm.scroll();
        };

        vm.clear = function () {
          if (vm.streaming) {
            vm.stop();
          }
          vm.stopped = false;
          vm.resetConversation();
          vm.input = '';
        };

        vm.newSession = function () {
          if (vm.streaming) {
            return;
          }
          vm.sessionId = null;
          vm.lastElapsed = null;
          UiService.info('已开启新会话，下一条消息会创建新的服务端会话。');
        };

        vm.scroll = function () {
          $timeout(function () {
            var container = $document[0].getElementById('chat-scroll');
            if (container) {
              container.scrollTop = container.scrollHeight;
            }
          }, 0, false);
        };

        $scope.$on('$destroy', function () {
          destroyed = true;
          vm.stopped = true;
          if (vm.abortController) {
            try {
              vm.abortController.abort();
            } catch (err) {
              // Ignore abort failures during teardown.
            }
          }
          vm.abortController = null;
        });

        vm.load();
      }
    ]);
}());
