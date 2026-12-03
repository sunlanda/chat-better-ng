/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('DocumentsController',
    ['$scope', '$document', '$q', '$timeout', 'APP', 'ApiService', 'UiService',
      function ($scope, $document, $q, $timeout, APP, ApiService, UiService) {
        var vm = this;
        var destroyed = false;
        var loadSequence = 0;
        var queueSequence = 0;
        var jobTimer = null;

        vm.loading = true;
        vm.error = '';
        vm.docs = [];
        vm.total = 0;
        vm.page = 0;
        vm.size = 20;
        vm.totalPages = 1;
        vm.pageSizes = [10, 20, 50];
        vm.filters = { q: '', status: '' };

        vm.selected = {};
        vm.selectedCount = 0;
        vm.allSelected = false;

        vm.queue = [];
        vm.uploading = false;
        vm.uploadedCount = 0;
        vm.failedUploadCount = 0;

        vm.learning = false;
        vm.job = null;
        vm.jobPolling = false;
        vm.jobError = '';
        vm.deletingId = null;

        /* ---------------------------------------------------------------- *
         * List / filters / pagination
         * ---------------------------------------------------------------- */

        vm.load = function () {
          if (destroyed) {
            return $q.when();
          }
          var sequence = loadSequence + 1;
          loadSequence = sequence;

          vm.loading = true;
          vm.error = '';

          return ApiService.listDocuments({
            page: vm.page,
            size: vm.size,
            status: vm.filters.status,
            q: (vm.filters.q || '').trim()
          }).then(function (response) {
            if (destroyed || sequence !== loadSequence) {
              return;
            }
            var payload = response.data || {};
            vm.docs = angular.isArray(payload.items) ? payload.items : [];
            vm.total = angular.isNumber(payload.total) ? payload.total : vm.docs.length;
            if (angular.isNumber(payload.page)) {
              vm.page = payload.page;
            }
            if (angular.isNumber(payload.size) && payload.size > 0) {
              vm.size = payload.size;
            }
            vm.totalPages = Math.max(1, Math.ceil(vm.total / vm.size));
            if (vm.page > vm.totalPages - 1) {
              vm.page = vm.totalPages - 1;
            }
            vm.pruneSelection();
          }).catch(function (rejection) {
            if (destroyed || sequence !== loadSequence) {
              return;
            }
            vm.error = ApiService.describeError(rejection);
          }).finally(function () {
            if (!destroyed && sequence === loadSequence) {
              vm.loading = false;
            }
          });
        };

        vm.hasFilters = function () {
          return !!(vm.filters.q || vm.filters.status);
        };

        vm.onSearch = function () {
          vm.page = 0;
          vm.clearSelection();
          vm.load();
        };

        vm.onStatusChange = function () {
          vm.page = 0;
          vm.clearSelection();
          vm.load();
        };

        vm.clearSearch = function () {
          vm.filters.q = '';
          vm.onSearch();
        };

        vm.clearFilters = function () {
          vm.filters.q = '';
          vm.filters.status = '';
          vm.page = 0;
          vm.clearSelection();
          vm.load();
        };

        vm.changePage = function (delta) {
          var next = vm.page + delta;
          if (next < 0 || next > vm.totalPages - 1 || next === vm.page) {
            return;
          }
          vm.page = next;
          vm.clearSelection();
          vm.load();
        };

        vm.changeSize = function () {
          vm.page = 0;
          vm.clearSelection();
          vm.load();
        };

        /* ---------------------------------------------------------------- *
         * Selection + batch learning
         * ---------------------------------------------------------------- */

        vm.isSelected = function (id) {
          return !!vm.selected[id];
        };

        vm.toggleSelect = function (doc) {
          if (vm.selected[doc.id]) {
            delete vm.selected[doc.id];
          } else {
            vm.selected[doc.id] = true;
          }
          vm.syncSelection();
        };

        vm.toggleAll = function () {
          if (vm.allSelected) {
            vm.selected = {};
          } else {
            vm.selected = {};
            angular.forEach(vm.docs, function (doc) {
              vm.selected[doc.id] = true;
            });
          }
          vm.syncSelection();
        };

        vm.syncSelection = function () {
          var count = 0;
          var every = vm.docs.length > 0;
          angular.forEach(vm.docs, function (doc) {
            if (vm.selected[doc.id]) {
              count += 1;
            } else {
              every = false;
            }
          });
          vm.selectedCount = count;
          vm.allSelected = every && count > 0;
        };

        vm.pruneSelection = function () {
          var next = {};
          angular.forEach(vm.docs, function (doc) {
            if (vm.selected[doc.id]) {
              next[doc.id] = true;
            }
          });
          vm.selected = next;
          vm.syncSelection();
        };

        vm.clearSelection = function () {
          vm.selected = {};
          vm.selectedCount = 0;
          vm.allSelected = false;
        };

        vm.eligibleSelectedIds = function () {
          var ids = [];
          angular.forEach(vm.docs, function (doc) {
            if (vm.selected[doc.id] && doc.status !== 'PROCESSING') {
              ids.push(doc.id);
            }
          });
          return ids;
        };

        vm.eligibleCount = function () {
          return vm.eligibleSelectedIds().length;
        };

        vm.canBatchLearn = function () {
          var count = vm.eligibleCount();
          return !vm.learning && !vm.uploading && vm.selectedCount > 0 &&
            count > 0 && count <= APP.maxLearnBatch;
        };

        vm.batchLearnHint = function () {
          if (vm.uploading) {
            return '请等待当前上传完成。';
          }
          if (vm.learning) {
            return '正在启动学习任务…';
          }
          if (vm.selectedCount === 0) {
            return '请先选择要学习的文档。';
          }
          if (vm.eligibleCount() === 0) {
            return '所选文档均在处理中，暂时无法学习。';
          }
          if (vm.eligibleCount() > APP.maxLearnBatch) {
            return '单次最多学习 ' + APP.maxLearnBatch + ' 份文档。';
          }
          return '学习选中的 ' + vm.eligibleCount() + ' 份文档。';
        };

        vm.startLearn = function () {
          if (!vm.canBatchLearn()) {
            UiService.warn(vm.batchLearnHint());
            return;
          }

          var ids = vm.eligibleSelectedIds();
          vm.learning = true;

          ApiService.learnDocuments(ids).then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            if (!payload.jobId) {
              UiService.error('服务器未返回学习任务编号，请刷新后重试。');
              return;
            }
            vm.job = {
              id: payload.jobId,
              status: payload.status || 'QUEUED',
              total: payload.total || ids.length,
              processed: 0,
              failed: 0,
              errorMessage: null
            };
            vm.clearSelection();
            if (payload.status && payload.status !== 'QUEUED' && payload.status !== 'RUNNING') {
              UiService.info('学习任务已创建，正在处理 ' + (payload.total || ids.length) + ' 份文档。');
            } else {
              UiService.success('已开始学习 ' + (payload.total || ids.length) + ' 份文档。');
            }
            vm.pollJob(payload.jobId);
            vm.load();
          }).catch(function (rejection) {
            if (!destroyed) {
              UiService.error(ApiService.describeError(rejection));
            }
          }).finally(function () {
            vm.learning = false;
          });
        };

        /* ---------------------------------------------------------------- *
         * Job polling
         * ---------------------------------------------------------------- */

        function isTerminal(status) {
          return status === 'COMPLETED' || status === 'PARTIAL' || status === 'FAILED';
        }

        vm.stopPolling = function () {
          if (jobTimer) {
            $timeout.cancel(jobTimer);
            jobTimer = null;
          }
          vm.jobPolling = false;
        };

        vm.pollJob = function (jobId) {
          vm.stopPolling();
          vm.jobError = '';
          vm.jobPolling = true;

          function tick() {
            if (destroyed || !vm.job || vm.job.id !== jobId) {
              vm.jobPolling = false;
              return;
            }
            ApiService.getJob(jobId).then(function (response) {
              if (destroyed || !vm.job || vm.job.id !== jobId) {
                return;
              }
              var payload = response.data || {};
              vm.job = angular.extend({}, vm.job, payload, { id: jobId });

              if (isTerminal(payload.status)) {
                vm.stopPolling();
                if (payload.status === 'COMPLETED') {
                  UiService.success('学习完成：' + (payload.processed || vm.job.total || 0) + ' 份文档已处理。');
                } else if (payload.status === 'PARTIAL') {
                  UiService.warn('部分文档学习失败，请检查文档状态后重试。');
                } else {
                  UiService.error('学习任务失败' + (payload.errorMessage ? '：' + payload.errorMessage : '。'));
                }
                vm.load();
              } else {
                jobTimer = $timeout(tick, 1500);
              }
            }).catch(function (rejection) {
              if (destroyed) {
                return;
              }
              vm.stopPolling();
              vm.jobError = ApiService.describeError(rejection);
            });
          }

          jobTimer = $timeout(tick, 1500);
        };

        vm.jobPercent = function () {
          if (!vm.job) {
            return 0;
          }
          var total = Number(vm.job.total) || 0;
          var processed = Number(vm.job.processed) || 0;
          var failed = Number(vm.job.failed) || 0;
          if (total <= 0) {
            return isTerminal(vm.job.status) ? 100 : 0;
          }
          return Math.max(0, Math.min(100, Math.round(((processed + failed) / total) * 100)));
        };

        vm.dismissJob = function () {
          vm.stopPolling();
          vm.job = null;
          vm.jobError = '';
        };

        /* ---------------------------------------------------------------- *
         * Upload queue
         * ---------------------------------------------------------------- */

        vm.pickFiles = function () {
          if (vm.uploading) {
            UiService.warn('正在上传，请等待当前上传完成。');
            return;
          }
          var input = $document[0].getElementById('doc-file-input');
          if (input) {
            input.click();
          }
        };

        vm.onDropzoneKeydown = function (event) {
          var key = event.keyCode || event.which;
          if (key === 13 || key === 32) {
            event.preventDefault();
            vm.pickFiles();
          }
        };

        function validateFile(file) {
          var name = (file && file.name) || '';
          var dot = name.lastIndexOf('.');
          var ext = dot >= 0 ? name.slice(dot + 1).toLowerCase() : '';

          if (!file || file.size === 0) {
            return '文件内容为空，无法上传。';
          }
          if (APP.acceptedExtensions.indexOf(ext) === -1) {
            return '不支持的文件类型，仅支持 PDF / DOC / DOCX / TXT / MD。';
          }
          if (file.size > APP.maxUploadBytes) {
            return '文件超过 30 MB 上限。';
          }
          return '';
        }

        vm.handleFiles = function (files) {
          if (destroyed) {
            return;
          }
          if (vm.uploading) {
            UiService.warn('正在上传，请等待当前上传完成。');
            return;
          }

          var list = angular.isArray(files) ? files : Array.prototype.slice.call(files || []);
          if (!list.length) {
            return;
          }

          var accepted = [];
          angular.forEach(list, function (file) {
            var problem = validateFile(file);
            queueSequence += 1;
            var item = {
              id: queueSequence,
              name: file.name,
              size: file.size,
              status: problem ? 'error' : 'waiting',
              progress: 0,
              error: problem,
              file: problem ? null : file,
              documentId: null
            };
            vm.queue.push(item);
            if (!problem) {
              accepted.push(item);
            }
          });

          if (!accepted.length) {
            UiService.error('没有可上传的文件，请检查文件类型与大小。');
            return;
          }

          vm.uploadItems(accepted);
        };

        vm.uploadItems = function (items) {
          var batches = [];
          var i;
          for (i = 0; i < items.length; i += APP.maxFilesPerRequest) {
            batches.push(items.slice(i, i + APP.maxFilesPerRequest));
          }

          vm.uploading = true;
          vm.uploadedCount = 0;
          vm.failedUploadCount = 0;

          var chain = $q.when();

          angular.forEach(batches, function (batch) {
            chain = chain.then(function () {
              return uploadBatch(batch);
            });
          });

          chain.then(function () {
            vm.uploading = false;
            if (destroyed) {
              return;
            }
            if (vm.uploadedCount > 0) {
              vm.page = 0;
              vm.clearSelection();
              vm.load();
            }
            if (vm.uploadedCount > 0 && vm.failedUploadCount === 0) {
              UiService.success('已上传 ' + vm.uploadedCount + ' 份文档，系统将陆续解析。');
            } else if (vm.uploadedCount > 0) {
              UiService.warn('已上传 ' + vm.uploadedCount + ' 份，另有 ' + vm.failedUploadCount + ' 份失败，请查看上传队列。');
            } else {
              UiService.error('文件上传失败，请查看上传队列中的原因。');
            }
          });
        };

        function uploadBatch(batch) {
          angular.forEach(batch, function (item) {
            item.status = 'uploading';
            item.progress = 0;
            item.error = '';
          });

          var files = [];
          angular.forEach(batch, function (item) {
            if (item.file) {
              files.push(item.file);
            }
          });

          if (!files.length) {
            angular.forEach(batch, function (item) {
              item.status = 'error';
              item.error = '文件已失效，请重新选择。';
            });
            return $q.when();
          }

          return ApiService.uploadDocuments(files, function (event) {
            if (!event || !event.lengthComputable || !event.total) {
              return;
            }
            var percent = Math.max(0, Math.min(99, Math.round((event.loaded / event.total) * 100)));
            $scope.$applyAsync(function () {
              angular.forEach(batch, function (item) {
                if (item.status === 'uploading') {
                  item.progress = percent;
                }
              });
            });
          }).then(function (response) {
            var payload = response && response.data ? response.data : {};
            var documents = angular.isArray(payload.documents) ? payload.documents : [];
            var errors = angular.isArray(payload.errors) ? payload.errors : [];
            var used = [];
            angular.forEach(batch, function (item) {
              var document = null;
              var error = null;
              var i;
              for (i = 0; i < documents.length; i += 1) {
                if (!used[i] && documents[i] && documents[i].fileName === item.name) {
                  document = documents[i];
                  used[i] = true;
                  break;
                }
              }
              for (i = 0; i < errors.length; i += 1) {
                if (errors[i] && errors[i].fileName === item.name) {
                  error = errors[i];
                  break;
                }
              }
              item.file = null;
              if (document) {
                item.status = 'success';
                item.progress = 100;
                item.error = '';
                item.documentId = document.id;
                vm.uploadedCount += 1;
              } else {
                item.status = 'error';
                item.progress = 0;
                item.error = error && error.message
                  ? error.message
                  : '服务器未接收该文件，请重试。';
                vm.failedUploadCount += 1;
              }
            });
          }, function (rejection) {
            var message = ApiService.describeError(rejection, '上传失败，请重试。');
            angular.forEach(batch, function (item) {
              item.status = 'error';
              item.error = message;
              item.file = null;
              vm.failedUploadCount += 1;
            });
            UiService.error(message);
          });
        }

        vm.countStatus = function (status) {
          var count = 0;
          angular.forEach(vm.queue, function (item) {
            if (item.status === status) {
              count += 1;
            }
          });
          return count;
        };

        vm.removeQueueItem = function (item) {
          if (item.status === 'uploading') {
            return;
          }
          var index = vm.queue.indexOf(item);
          if (index !== -1) {
            vm.queue.splice(index, 1);
          }
        };

        vm.clearFinished = function () {
          if (vm.uploading) {
            return;
          }
          var remaining = [];
          angular.forEach(vm.queue, function (item) {
            if (item.status !== 'success' && item.status !== 'error') {
              remaining.push(item);
            }
          });
          vm.queue = remaining;
        };

        /* ---------------------------------------------------------------- *
         * Delete
         * ---------------------------------------------------------------- */

        vm.remove = function (doc) {
          if (!doc || vm.deletingId) {
            return;
          }

          UiService.confirm({
            title: '删除这份文档？',
            message: '「' + doc.fileName + '」及其所有章节与知识切片将被永久删除。',
            detail: '此操作不可撤销，嵌入助手将无法再引用该文档。',
            confirmText: '删除文档',
            danger: true
          }).then(function (confirmed) {
            if (!confirmed || destroyed) {
              return;
            }
            vm.deletingId = doc.id;
            ApiService.deleteDocument(doc.id).then(function () {
              if (destroyed) {
                return;
              }
              delete vm.selected[doc.id];
              if (vm.docs.length === 1 && vm.page > 0) {
                vm.page -= 1;
              }
              UiService.success('文档「' + doc.fileName + '」已删除。');
              vm.load();
            }).catch(function (rejection) {
              if (!destroyed) {
                UiService.error(ApiService.describeError(rejection));
              }
            }).finally(function () {
              if (!destroyed) {
                vm.deletingId = null;
              }
            });
          });
        };

        $scope.$on('$destroy', function () {
          destroyed = true;
          vm.stopPolling();
        });

        vm.load();
      }
    ]);
}());
