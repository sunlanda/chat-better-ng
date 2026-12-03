/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('ShellController',
    ['$scope', '$rootScope', '$location', '$document', 'AuthService', 'UiService', 'ROLE_LABELS',
      function ($scope, $rootScope, $location, $document, AuthService, UiService, ROLE_LABELS) {
        var vm = this;

        var PAGE_META = {
          '/dashboard': { title: '概览', eyebrow: 'WORKSPACE OVERVIEW' },
          '/documents': { title: '知识库', eyebrow: 'KNOWLEDGE BASE' },
          '/playground': { title: '调试台', eyebrow: 'PLAYGROUND' },
          '/settings': { title: '嵌入设置', eyebrow: 'EMBED SETTINGS' }
        };

        vm.ui = UiService;
        vm.drawerOpen = false;
        vm.visible = false;
        vm.user = {};
        vm.tenant = {};
        vm.pageTitle = '概览';
        vm.pageEyebrow = 'WORKSPACE OVERVIEW';
        vm.initials = '?';
        vm.roleLabel = '成员';

        function initialsOf(user) {
          if (!user) {
            return '?';
          }
          var source = (user.displayName || user.email || '?').trim();
          if (!source) {
            return '?';
          }
          var parts = source.split(/\s+/);
          if (parts.length >= 2) {
            return (parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
          }
          return source.slice(0, 2).toUpperCase();
        }

        function metaFor(path) {
          if (path.indexOf('/documents/') === 0) {
            return { title: '文档详情', eyebrow: 'KNOWLEDGE BASE' };
          }
          return PAGE_META[path] || PAGE_META['/dashboard'];
        }

        function sync() {
          var path = $location.path();
          var authenticated = AuthService.isAuthenticated();
          var meta = metaFor(path);

          vm.visible = authenticated && path !== '/login';
          vm.user = AuthService.getUser() || {};
          vm.tenant = AuthService.getTenant() || {};
          vm.initials = initialsOf(vm.user);
          vm.roleLabel = ROLE_LABELS[vm.user.role] || '成员';
          vm.pageTitle = meta.title;
          vm.pageEyebrow = meta.eyebrow;

          if (!vm.visible) {
            vm.drawerOpen = false;
          }
        }

        vm.isActive = function (basePath) {
          var path = $location.path();
          if (basePath === '/dashboard') {
            return path === '/dashboard' || path === '/';
          }
          return path === basePath || path.indexOf(basePath + '/') === 0;
        };

        vm.toggleDrawer = function () {
          vm.drawerOpen = !vm.drawerOpen;
        };

        vm.closeDrawer = function () {
          vm.drawerOpen = false;
        };

        vm.skipToContent = function () {
          var main = $document[0].getElementById('main-content');
          if (main && typeof main.focus === 'function') {
            main.focus();
          }
        };

        vm.logout = function () {
          AuthService.logout();
          vm.drawerOpen = false;
          UiService.info('已退出登录。');
          $location.path('/login');
        };

        function onKeydown(event) {
          var key = event.keyCode || event.which;
          if (key === 27 && vm.drawerOpen) {
            $scope.$applyAsync(vm.closeDrawer);
          }
        }

        $document.on('keydown', onKeydown);

        $rootScope.$on('$routeChangeSuccess', function () {
          vm.drawerOpen = false;
          sync();
        });
        $rootScope.$on('auth:changed', sync);

        $scope.$on('$destroy', function () {
          $document.off('keydown', onKeydown);
        });

        sync();
      }
    ]);
}());
