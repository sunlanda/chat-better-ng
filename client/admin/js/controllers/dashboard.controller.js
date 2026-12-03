/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('DashboardController',
    ['$scope', '$q', 'ApiService', 'AuthService', 'UiService',
      function ($scope, $q, ApiService, AuthService, UiService) {
        var vm = this;
        var destroyed = false;

        vm.loading = true;
        vm.jobsLoading = true;
        vm.error = '';
        vm.jobsError = '';
        vm.recent = [];
        vm.jobs = [];
        vm.stats = {
          total: 0,
          ready: 0,
          processing: 0,
          failed: 0,
          uploaded: 0,
          chunks: 0,
          categories: 0,
          readyPct: 0
        };

        var user = AuthService.getUser() || {};
        vm.greeting = buildGreeting(user.displayName || user.email || '管理员');

        function buildGreeting(name) {
          var hour = new Date().getHours();
          var word = '你好';
          if (hour < 6) {
            word = '夜深了';
          } else if (hour < 12) {
            word = '早上好';
          } else if (hour < 14) {
            word = '中午好';
          } else if (hour < 19) {
            word = '下午好';
          } else {
            word = '晚上好';
          }
          return word + '，' + name;
        }

        function toTime(value) {
          var time = Date.parse(value);
          return isNaN(time) ? 0 : time;
        }

        function computeStats(payload) {
          var items = angular.isArray(payload.items) ? payload.items : [];
          var total = angular.isNumber(payload.total) ? payload.total : items.length;
          var categories = {};
          var stats = {
            total: total,
            ready: 0,
            processing: 0,
            failed: 0,
            uploaded: 0,
            chunks: 0,
            categories: 0,
            readyPct: 0
          };

          angular.forEach(items, function (doc) {
            if (doc.status === 'READY') {
              stats.ready += 1;
            } else if (doc.status === 'PROCESSING') {
              stats.processing += 1;
            } else if (doc.status === 'FAILED') {
              stats.failed += 1;
            } else if (doc.status === 'UPLOADED') {
              stats.uploaded += 1;
            }
            stats.chunks += Number(doc.chunkCount) || 0;
            if (doc.category) {
              categories[doc.category] = true;
            }
          });

          stats.categories = Object.keys(categories).length;
          stats.readyPct = total > 0 ? Math.round((stats.ready / total) * 100) : 0;
          return stats;
        }

        vm.jobPercent = function (job) {
          if (!job) {
            return 0;
          }
          var total = Number(job.total) || 0;
          var processed = Number(job.processed) || 0;
          if (total <= 0) {
            return job.status === 'COMPLETED' ? 100 : 0;
          }
          return Math.max(0, Math.min(100, Math.round((processed / total) * 100)));
        };

        vm.load = function () {
          if (destroyed) {
            return $q.when();
          }
          vm.error = '';
          vm.jobsError = '';
          vm.loading = true;
          vm.jobsLoading = true;

          var documents = ApiService.listDocuments({ page: 0, size: 100 }).then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            var items = angular.isArray(payload.items) ? payload.items : [];
            vm.stats = computeStats(payload);
            vm.recent = items.slice().sort(function (a, b) {
              return toTime(b.createdAt) - toTime(a.createdAt);
            }).slice(0, 5);
          }).catch(function (rejection) {
            if (destroyed) {
              return;
            }
            vm.error = ApiService.describeError(rejection);
          }).finally(function () {
            if (!destroyed) {
              vm.loading = false;
            }
          });

          var jobs = ApiService.listJobs({ page: 0, size: 5 }).then(function (response) {
            if (destroyed) {
              return;
            }
            var payload = response.data || {};
            vm.jobs = angular.isArray(payload.items) ? payload.items : [];
          }).catch(function (rejection) {
            if (destroyed) {
              return;
            }
            vm.jobsError = ApiService.describeError(rejection);
          }).finally(function () {
            if (!destroyed) {
              vm.jobsLoading = false;
            }
          });

          return $q.all([documents, jobs]);
        };

        vm.refresh = function () {
          vm.load().catch(angular.noop);
        };

        $scope.$on('$destroy', function () {
          destroyed = true;
        });

        vm.load();
      }
    ]);
}());
