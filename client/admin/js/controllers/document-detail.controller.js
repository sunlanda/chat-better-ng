/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('DocumentDetailController',
    ['$scope', '$routeParams', '$timeout', 'ApiService', 'UiService',
      function ($scope, $routeParams, $timeout, ApiService, UiService) {
        var vm = this;
        var documentId = $routeParams.id;
        var jobTimer = null;
        var destroyed = false;

        vm.loading = true;
        vm.error = '';
        vm.document = null;
        vm.chapters = [];
        vm.openChapter = null;

        vm.learning = false;
        vm.learnJob = null;
        vm.learnPolling = false;

        vm.load = function () {
          if (destroyed) {
            return;
          }
          vm.loading = true;
          vm.error = '';

          ApiService.getDocument(documentId).then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            vm.document = payload.document || null;
            vm.chapters = angular.isArray(payload.chapters) ? payload.chapters : [];

            if (!vm.document) {
              vm.error = '文档不存在或已被删除。';
              return;
            }

            var openStillExists = false;
            angular.forEach(vm.chapters, function (chapter) {
              if (chapter.id === vm.openChapter) {
                openStillExists = true;
              }
            });
            if (!openStillExists) {
              vm.openChapter = vm.chapters.length ? vm.chapters[0].id : null;
            }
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

        vm.canLearn = function () {
          if (!vm.document || vm.learning) {
            return false;
          }
          return vm.document.status === 'UPLOADED' || vm.document.status === 'FAILED';
        };

        function isTerminal(status) {
          return status === 'COMPLETED' || status === 'PARTIAL' || status === 'FAILED';
        }

        vm.learnPercent = function () {
          if (!vm.learnJob) {
            return 0;
          }
          var total = Number(vm.learnJob.total) || 0;
          var processed = Number(vm.learnJob.processed) || 0;
          if (total <= 0) {
            return isTerminal(vm.learnJob.status) ? 100 : 0;
          }
          return Math.max(0, Math.min(100, Math.round((processed / total) * 100)));
        };

        vm.stopLearnPolling = function () {
          if (jobTimer) {
            $timeout.cancel(jobTimer);
            jobTimer = null;
          }
          vm.learnPolling = false;
        };

        vm.pollLearnJob = function (jobId) {
          vm.stopLearnPolling();
          vm.learnPolling = true;

          function tick() {
            if (destroyed || !vm.learnJob || vm.learnJob.id !== jobId) {
              vm.learnPolling = false;
              return;
            }
            ApiService.getJob(jobId).then(function (response) {
              if (destroyed || !vm.learnJob || vm.learnJob.id !== jobId) {
                return;
              }
              var payload = response.data || {};
              vm.learnJob = angular.extend({}, vm.learnJob, payload, { id: jobId });

              if (isTerminal(payload.status)) {
                vm.stopLearnPolling();
                vm.learning = false;
                if (payload.status === 'COMPLETED') {
                  UiService.success('学习完成，文档已可用于回答。');
                } else if (payload.status === 'PARTIAL') {
                  UiService.warn('部分内容学习失败，请检查文档内容。');
                } else {
                  UiService.error('学习失败' + (payload.errorMessage ? '：' + payload.errorMessage : '。'));
                }
                vm.load();
              } else {
                jobTimer = $timeout(tick, 1500);
              }
            }).catch(function (rejection) {
              if (destroyed) {
                return;
              }
              vm.stopLearnPolling();
              vm.learning = false;
              UiService.error(ApiService.describeError(rejection));
            });
          }

          jobTimer = $timeout(tick, 1500);
        };

        vm.startLearn = function () {
          if (!vm.canLearn()) {
            return;
          }
          vm.learning = true;

          ApiService.learnDocuments([documentId]).then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            if (!payload.jobId) {
              vm.learning = false;
              UiService.error('服务器未返回学习任务编号，请稍后重试。');
              return;
            }
            vm.learnJob = {
              id: payload.jobId,
              status: payload.status || 'QUEUED',
              total: payload.total || 1,
              processed: 0,
              failed: 0,
              errorMessage: null
            };
            UiService.success('已开始学习，正在解析文档。');
            vm.pollLearnJob(payload.jobId);
          }).catch(function (rejection) {
            if (!destroyed) {
              vm.learning = false;
              UiService.error(ApiService.describeError(rejection));
            }
          });
        };

        vm.dismissLearnJob = function () {
          vm.stopLearnPolling();
          vm.learnJob = null;
          vm.learning = false;
        };

        vm.toggleChapter = function (chapterId) {
          vm.openChapter = vm.openChapter === chapterId ? null : chapterId;
        };

        $scope.$on('$destroy', function () {
          destroyed = true;
          vm.stopLearnPolling();
        });

        vm.load();
      }
    ]);
}());
