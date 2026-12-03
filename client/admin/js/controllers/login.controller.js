/* global angular: false */
(function () {
  'use strict';

  angular.module('chatBetterAdmin').controller('LoginController',
    ['$rootScope', '$location', 'AuthService', 'ApiService', 'UiService',
      function ($rootScope, $location, AuthService, ApiService, UiService) {
        var vm = this;
        var EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

        vm.credentials = {
          tenantSlug: 'demo',
          email: 'admin@demo.local',
          password: 'ChangeMe123!'
        };
        vm.showPassword = false;
        vm.loading = false;
        vm.submitted = false;
        vm.error = '';

        vm.togglePassword = function () {
          vm.showPassword = !vm.showPassword;
        };

        function requiredMessage(field) {
          if (field === 'tenantSlug') {
            return '请输入租户 Slug，例如 demo。';
          }
          if (field === 'email') {
            return '请输入登录邮箱。';
          }
          return '请输入密码。';
        }

        vm.fieldError = function (field) {
          if (!vm.submitted) {
            return '';
          }
          var value = vm.credentials[field];
          if (!value || (typeof value === 'string' && !value.trim())) {
            return requiredMessage(field);
          }
          if (field === 'email' && !EMAIL_RE.test(value.trim())) {
            return '邮箱格式看起来不正确。';
          }
          return '';
        };

        vm.submit = function () {
          vm.submitted = true;
          vm.error = '';

          var credentials = {
            tenantSlug: (vm.credentials.tenantSlug || '').trim(),
            email: (vm.credentials.email || '').trim(),
            password: vm.credentials.password || ''
          };

          if (!credentials.tenantSlug || !credentials.email || !credentials.password) {
            vm.error = '请完整填写租户 Slug、邮箱和密码。';
            return;
          }
          if (!EMAIL_RE.test(credentials.email)) {
            vm.error = '请输入有效的邮箱地址。';
            return;
          }
          if (vm.loading) {
            return;
          }

          vm.loading = true;
          AuthService.login(credentials).then(function (session) {
            var user = (session && session.user) || {};
            UiService.success('欢迎回来，' + (user.displayName || '管理员') + '。');
            var returnTo = $rootScope.returnTo;
            $rootScope.returnTo = null;
            if (returnTo && returnTo !== '/login' && returnTo !== '/') {
              $location.path(returnTo);
            } else {
              $location.path('/dashboard');
            }
          }).catch(function (rejection) {
            vm.error = ApiService.describeError(rejection, '登录失败，请稍后重试。');
          }).finally(function () {
            vm.loading = false;
          });
        };
      }
    ]);
}());
