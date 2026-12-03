/*!
 * ChatBetter embeddable widget
 * Dependency-free vanilla JS. Served from /embed/chat.js.
 *
 * Usage:
 *   <script src="https://your-server/embed/chat.js"
 *           data-key="pk_..."
 *           data-api="https://your-server"
 *           defer></script>
 */
(function () {
  'use strict';

  var GUARD_KEY = '__chatBetterNgEmbedLoaded__';
  if (window[GUARD_KEY]) {
    return;
  }

  var MAX_MESSAGE_LENGTH = 2000;
  var MAX_ANSWER_LENGTH = 50000;
  var MAX_STORED_MESSAGES = 40;
  var CONNECT_TIMEOUT_MS = 30000;
  var WIDGET_CSS;
  var ICON_DEFS;

  var scriptContext = resolveScriptContext();
  if (!scriptContext) {
    return;
  }

  window[GUARD_KEY] = true;

  var PUBLIC_KEY = scriptContext.key;
  var API_BASE = scriptContext.api;
  var MESSAGES_KEY = 'cbn_messages_' + PUBLIC_KEY;
  var VISITOR_KEY = 'cbn_visitor';
  var SESSION_KEY = 'cbn_session';
  var SESSION_MAP_PREFIX = 'k:';

  var state = {
    mounted: false,
    globalBound: false,
    configStatus: 'idle',
    config: null,
    configError: '',
    configAttempt: 0,
    isOpen: false,
    isStreaming: false,
    confirmVisible: false,
    messages: [],
    suggestions: [],
    sessionId: null,
    visitorId: '',
    active: null,
    requestSeq: 0,
    scrollQueued: false
  };

  var dom = {};

  WIDGET_CSS = `
    :host {
      all: initial;
    }
    *,
    *::before,
    *::after {
      box-sizing: border-box;
    }
    [hidden] {
      display: none !important;
    }
    .cbn-root {
      color-scheme: light;
      --cbn-primary: #4f46e5;
      --cbn-primary-deep: #3f37c9;
      --cbn-on-primary: #ffffff;
      --cbn-primary-soft: rgba(79, 70, 229, 0.1);
      --cbn-primary-mist: rgba(79, 70, 229, 0.18);
      --cbn-focus: #4338ca;
      --cbn-canvas: #f7f3ea;
      --cbn-paper: #fffdf9;
      --cbn-paper-strong: #ffffff;
      --cbn-ink: #211d18;
      --cbn-ink-soft: #4b443b;
      --cbn-muted: #6f6659;
      --cbn-muted-soft: #756b5c;
      --cbn-line: #e9e1d4;
      --cbn-line-strong: #dcd1c0;
      --cbn-danger: #9a3412;
      --cbn-edge: 24px;
      position: fixed;
      inset: 0;
      z-index: 2147483000;
      pointer-events: none;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC",
        "Hiragino Sans GB", "Microsoft YaHei", "Noto Sans CJK SC", sans-serif;
      font-size: 14px;
      line-height: 1.5;
      color: var(--cbn-ink);
      text-align: left;
      direction: ltr;
      letter-spacing: 0;
      -webkit-font-smoothing: antialiased;
      text-rendering: optimizeLegibility;
    }
    .cbn-root button,
    .cbn-root textarea,
    .cbn-root input {
      font: inherit;
      letter-spacing: inherit;
    }
    .cbn-root button {
      -webkit-appearance: none;
      appearance: none;
      border: 0;
      background: none;
      color: inherit;
      cursor: pointer;
    }
    .cbn-root button:disabled {
      cursor: not-allowed;
    }
    .cbn-root button:focus-visible,
    .cbn-root textarea:focus-visible,
    .cbn-root summary:focus-visible {
      outline: 2px solid var(--cbn-focus);
      outline-offset: 2px;
    }
    .cbn-sr-only {
      position: absolute !important;
      width: 1px !important;
      height: 1px !important;
      padding: 0 !important;
      margin: -1px !important;
      overflow: hidden !important;
      clip: rect(0, 0, 0, 0) !important;
      white-space: nowrap !important;
      border: 0 !important;
    }
    .cbn-icon {
      display: block;
      width: 18px;
      height: 18px;
      flex: 0 0 auto;
      pointer-events: none;
    }

    /* Launcher */
    .cbn-launcher {
      position: fixed;
      bottom: calc(var(--cbn-edge) + env(safe-area-inset-bottom, 0px));
      right: calc(var(--cbn-edge) + env(safe-area-inset-right, 0px));
      width: 58px;
      height: 58px;
      border-radius: 50%;
      display: grid;
      place-items: center;
      color: var(--cbn-on-primary);
      background:
        radial-gradient(120% 120% at 22% 12%, rgba(255, 255, 255, 0.28), transparent 42%),
        linear-gradient(145deg, var(--cbn-primary) 0%, var(--cbn-primary-deep) 100%);
      box-shadow:
        0 20px 42px -14px rgba(28, 23, 17, 0.46),
        0 7px 18px rgba(28, 23, 17, 0.17),
        inset 0 1px 0 rgba(255, 255, 255, 0.42);
      pointer-events: auto;
      z-index: 3;
      transition:
        transform 180ms ease,
        box-shadow 180ms ease,
        opacity 180ms ease;
      animation: cbn-launcher-in 480ms cubic-bezier(0.2, 0.9, 0.3, 1.2) both;
    }
    .cbn-launcher:hover {
      transform: translateY(-2px) scale(1.025);
      box-shadow:
        0 24px 48px -14px rgba(28, 23, 17, 0.5),
        0 9px 22px rgba(28, 23, 17, 0.18),
        inset 0 1px 0 rgba(255, 255, 255, 0.45);
    }
    .cbn-launcher:active {
      transform: scale(0.96);
    }
    .cbn-launcher::before {
      content: "";
      position: absolute;
      inset: -7px;
      border-radius: inherit;
      border: 1px solid var(--cbn-primary);
      opacity: 0;
      pointer-events: none;
      animation: cbn-pulse-ring 3.6s ease-out 1.8s infinite;
    }
    .cbn-launcher .cbn-icon {
      width: 25px;
      height: 25px;
      filter: drop-shadow(0 1px 1px rgba(28, 23, 17, 0.18));
    }
    .cbn-online-dot {
      position: absolute;
      right: 4px;
      bottom: 5px;
      width: 14px;
      height: 14px;
      border-radius: 50%;
      background: #22c55e;
      border: 3px solid var(--cbn-paper);
      box-shadow: 0 0 0 1px rgba(22, 101, 52, 0.12);
    }
    .cbn-root.is-open .cbn-launcher {
      opacity: 0;
      pointer-events: none;
      transform: translateY(7px) scale(0.86);
      animation: none;
    }
    .cbn-root.is-open .cbn-launcher::before {
      display: none;
    }

    /* Panel */
    .cbn-panel {
      position: fixed;
      bottom: calc(var(--cbn-edge) + env(safe-area-inset-bottom, 0px));
      right: calc(var(--cbn-edge) + env(safe-area-inset-right, 0px));
      width: 380px;
      height: 580px;
      max-height: calc(100vh - 32px);
      display: flex;
      flex-direction: column;
      overflow: hidden;
      pointer-events: auto;
      z-index: 4;
      background: var(--cbn-paper);
      border: 1px solid var(--cbn-line-strong);
      border-radius: 18px;
      box-shadow:
        0 42px 100px -30px rgba(31, 25, 18, 0.5),
        0 18px 46px -18px rgba(31, 25, 18, 0.28),
        0 2px 8px rgba(31, 25, 18, 0.06),
        inset 0 1px 0 rgba(255, 255, 255, 0.9);
      transform-origin: bottom right;
      animation: cbn-panel-in 300ms cubic-bezier(0.2, 0.8, 0.2, 1) both;
    }
    .cbn-pos-bottom-left .cbn-launcher,
    .cbn-pos-bottom-left .cbn-panel {
      right: auto;
      left: calc(var(--cbn-edge) + env(safe-area-inset-left, 0px));
    }
    .cbn-pos-bottom-left .cbn-panel {
      transform-origin: bottom left;
    }
    .cbn-pos-top-right .cbn-launcher,
    .cbn-pos-top-right .cbn-panel {
      bottom: auto;
      top: calc(var(--cbn-edge) + env(safe-area-inset-top, 0px));
    }
    .cbn-pos-top-right .cbn-panel {
      transform-origin: top right;
    }
    .cbn-pos-top-left .cbn-launcher,
    .cbn-pos-top-left .cbn-panel {
      bottom: auto;
      top: calc(var(--cbn-edge) + env(safe-area-inset-top, 0px));
      right: auto;
      left: calc(var(--cbn-edge) + env(safe-area-inset-left, 0px));
    }
    .cbn-pos-top-left .cbn-panel {
      transform-origin: top left;
    }

    /* Header */
    .cbn-header {
      position: relative;
      flex: 0 0 auto;
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 16px 16px 14px;
      background:
        radial-gradient(120% 160% at 0% 0%, var(--cbn-primary-soft), transparent 56%),
        linear-gradient(135deg, #fffdfa 0%, #f7f2e8 100%);
      border-bottom: 1px solid var(--cbn-line);
    }
    .cbn-header::after {
      content: "";
      position: absolute;
      left: 16px;
      right: 16px;
      bottom: -1px;
      height: 1px;
      background: linear-gradient(90deg, transparent, var(--cbn-primary-soft), transparent);
      opacity: 0.9;
      pointer-events: none;
    }
    .cbn-avatar {
      position: relative;
      width: 43px;
      height: 43px;
      flex: 0 0 auto;
      border-radius: 14px;
      display: grid;
      place-items: center;
      overflow: hidden;
      color: var(--cbn-on-primary);
      font-size: 17px;
      font-weight: 700;
      line-height: 1;
      letter-spacing: -0.03em;
      background:
        radial-gradient(110% 110% at 20% 10%, rgba(255, 255, 255, 0.36), transparent 48%),
        linear-gradient(145deg, var(--cbn-primary), var(--cbn-primary-deep));
      box-shadow:
        0 7px 16px -6px var(--cbn-primary-mist),
        inset 0 1px 0 rgba(255, 255, 255, 0.4);
    }
    .cbn-avatar::after {
      content: "";
      position: absolute;
      inset: 0;
      border-radius: inherit;
      background: linear-gradient(160deg, rgba(255, 255, 255, 0.14), transparent 58%);
    }
    .cbn-avatar-initial {
      position: relative;
      z-index: 1;
    }
    .cbn-heading {
      flex: 1 1 auto;
      min-width: 0;
    }
    .cbn-title {
      margin: 0;
      font-size: 15px;
      line-height: 1.3;
      font-weight: 700;
      letter-spacing: -0.015em;
      color: var(--cbn-ink);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
    .cbn-subline {
      display: flex;
      align-items: center;
      gap: 5px;
      margin-top: 4px;
      font-size: 11.5px;
      line-height: 1.3;
      color: var(--cbn-muted);
      min-width: 0;
    }
    .cbn-status {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      flex: 0 0 auto;
      color: #166534;
      font-weight: 650;
    }
    .cbn-status-dot {
      width: 6px;
      height: 6px;
      border-radius: 50%;
      background: #22c55e;
      box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.13);
    }
    .cbn-sub-sep {
      color: #c5bbaa;
      flex: 0 0 auto;
    }
    .cbn-subtitle {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .cbn-header-actions {
      display: flex;
      align-items: center;
      gap: 3px;
      flex: 0 0 auto;
    }
    .cbn-icon-button {
      width: 32px;
      height: 32px;
      border-radius: 10px;
      display: grid;
      place-items: center;
      color: var(--cbn-muted);
      transition:
        color 160ms ease,
        background-color 160ms ease;
    }
    .cbn-icon-button:hover {
      color: var(--cbn-ink);
      background: rgba(33, 29, 24, 0.065);
    }
    .cbn-icon-button:active {
      background: rgba(33, 29, 24, 0.1);
    }
    .cbn-icon-button .cbn-icon {
      width: 17px;
      height: 17px;
    }

    /* Conversation */
    .cbn-body {
      position: relative;
      flex: 1 1 auto;
      min-height: 0;
      background:
        radial-gradient(115% 70% at 100% 0%, var(--cbn-primary-soft), transparent 56%),
        var(--cbn-canvas);
    }
    .cbn-thread {
      position: absolute;
      inset: 0;
      overflow-y: auto;
      overflow-x: hidden;
      overscroll-behavior: contain;
      padding: 17px 16px 10px;
      scrollbar-width: thin;
      scrollbar-color: #d2c8b8 transparent;
    }
    .cbn-thread::-webkit-scrollbar {
      width: 6px;
    }
    .cbn-thread::-webkit-scrollbar-track {
      background: transparent;
    }
    .cbn-thread::-webkit-scrollbar-thumb {
      background: #d7cdbd;
      border-radius: 99px;
    }
    .cbn-thread::-webkit-scrollbar-thumb:hover {
      background: #c1b5a2;
    }

    /* Welcome */
    .cbn-welcome {
      position: relative;
      overflow: hidden;
      margin: 0 0 16px;
      padding: 16px;
      border: 1px solid var(--cbn-line);
      border-radius: 16px;
      background:
        radial-gradient(140% 150% at 100% 0%, var(--cbn-primary-soft), transparent 55%),
        linear-gradient(145deg, #fffdfa 0%, #f8f1e5 100%);
      box-shadow:
        0 8px 24px -16px rgba(31, 25, 18, 0.2),
        inset 0 1px 0 rgba(255, 255, 255, 0.85);
    }
    .cbn-welcome-top {
      display: flex;
      align-items: flex-start;
      gap: 10px;
    }
    .cbn-welcome-mark {
      width: 29px;
      height: 29px;
      flex: 0 0 auto;
      border-radius: 9px;
      display: grid;
      place-items: center;
      color: var(--cbn-primary-deep);
      background: var(--cbn-primary-soft);
      border: 1px solid rgba(255, 255, 255, 0.7);
      font-size: 14px;
      line-height: 1;
    }
    .cbn-welcome-kicker {
      margin: 1px 0 0;
      color: var(--cbn-muted);
      font-size: 9.5px;
      font-weight: 750;
      letter-spacing: 0.14em;
      text-transform: uppercase;
    }
    .cbn-welcome-text {
      margin: 4px 0 0;
      color: var(--cbn-ink);
      font-size: 13.5px;
      line-height: 1.65;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .cbn-chips {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin-top: 14px;
    }
    .cbn-chip {
      width: 100%;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      padding: 9px 11px;
      border: 1px solid var(--cbn-line-strong);
      border-radius: 11px;
      background: rgba(255, 253, 249, 0.86);
      color: var(--cbn-ink-soft);
      text-align: left;
      font-size: 12.5px;
      line-height: 1.45;
      transition:
        transform 160ms ease,
        border-color 160ms ease,
        box-shadow 160ms ease,
        color 160ms ease;
    }
    .cbn-chip:hover {
      transform: translateY(-1px);
      border-color: var(--cbn-primary);
      color: var(--cbn-ink);
      box-shadow: 0 7px 16px -10px var(--cbn-primary-mist);
    }
    .cbn-chip .cbn-icon {
      width: 14px;
      height: 14px;
      color: var(--cbn-primary-deep);
    }

    /* Messages */
    .cbn-msg {
      display: flex;
      margin: 0 0 12px;
      min-width: 0;
    }
    .cbn-msg-user {
      justify-content: flex-end;
    }
    .cbn-msg-assistant {
      justify-content: flex-start;
    }
    .cbn-msg-col {
      display: flex;
      flex-direction: column;
      gap: 8px;
      min-width: 0;
      max-width: 88%;
    }
    .cbn-msg-user .cbn-msg-col {
      align-items: flex-end;
    }
    .cbn-bubble {
      min-width: 36px;
      padding: 10px 13px;
      border-radius: 14px;
      font-size: 13.5px;
      line-height: 1.68;
      overflow-wrap: anywhere;
      word-break: break-word;
    }
    .cbn-msg-assistant .cbn-bubble {
      color: var(--cbn-ink);
      background: var(--cbn-paper-strong);
      border: 1px solid var(--cbn-line);
      border-top-left-radius: 5px;
      box-shadow: 0 5px 16px -12px rgba(31, 25, 18, 0.28);
    }
    .cbn-msg-user .cbn-bubble {
      color: var(--cbn-on-primary);
      background:
        radial-gradient(120% 120% at 20% 0%, rgba(255, 255, 255, 0.16), transparent 48%),
        linear-gradient(145deg, var(--cbn-primary), var(--cbn-primary-deep));
      border-top-right-radius: 5px;
      box-shadow: 0 8px 20px -14px var(--cbn-primary-mist);
    }
    .cbn-user-text {
      margin: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      direction: auto;
    }
    .cbn-answer {
      direction: auto;
    }
    .cbn-answer p {
      margin: 0 0 0.62em;
    }
    .cbn-answer p:last-child {
      margin-bottom: 0;
    }
    .cbn-answer strong {
      font-weight: 750;
      color: var(--cbn-ink);
    }
    .cbn-answer code {
      padding: 1px 4px;
      border: 1px solid var(--cbn-line);
      border-radius: 5px;
      background: #f6f1e8;
      color: #3f37c9;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace;
      font-size: 0.9em;
      overflow-wrap: anywhere;
    }
    .cbn-answer ul {
      margin: 0.35em 0 0.65em;
      padding-left: 1.15em;
    }
    .cbn-answer li {
      margin: 0.2em 0;
      padding-left: 0.1em;
    }
    .cbn-answer.is-streaming > :last-child::after {
      content: "";
      display: inline-block;
      width: 2px;
      height: 0.95em;
      margin-left: 2px;
      vertical-align: -0.12em;
      border-radius: 2px;
      background: var(--cbn-primary-deep);
      animation: cbn-caret 1s steps(1) infinite;
    }
    .cbn-msg-enter {
      animation: cbn-message-in 260ms cubic-bezier(0.2, 0.8, 0.2, 1) both;
    }
    .cbn-typing {
      display: flex;
      align-items: center;
      gap: 4px;
      min-height: 22px;
      padding: 4px 2px;
    }
    .cbn-typing-dot {
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--cbn-muted-soft);
      animation: cbn-typing 1.2s ease-in-out infinite;
    }
    .cbn-typing-dot:nth-child(2) {
      animation-delay: 150ms;
    }
    .cbn-typing-dot:nth-child(3) {
      animation-delay: 300ms;
    }
    .cbn-bubble.is-error-bubble {
      background: #fffaf4;
      border-color: #f0d8c5;
    }
    .cbn-error {
      display: flex;
      flex-direction: column;
      gap: 7px;
      min-width: 210px;
      direction: auto;
    }
    .cbn-error-head {
      display: flex;
      align-items: center;
      gap: 6px;
      color: var(--cbn-danger);
      font-size: 12.5px;
      font-weight: 700;
    }
    .cbn-error-head .cbn-icon {
      width: 15px;
      height: 15px;
    }
    .cbn-error-message {
      margin: 0;
      color: var(--cbn-ink-soft);
      font-size: 12.5px;
      line-height: 1.55;
      overflow-wrap: anywhere;
    }
    .cbn-error-code {
      align-self: flex-start;
      max-width: 100%;
      padding: 2px 6px;
      border: 1px solid #f0d8c5;
      border-radius: 5px;
      background: #fff1e6;
      color: #8a2c0d;
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 10.5px;
      line-height: 1.45;
      overflow-wrap: anywhere;
    }
    .cbn-retry {
      align-self: flex-start;
      display: inline-flex;
      align-items: center;
      gap: 5px;
      margin-top: 1px;
      padding: 5px 9px;
      border: 1px solid #ead3c1;
      border-radius: 8px;
      background: #fffdf9;
      color: var(--cbn-danger);
      font-size: 11.5px;
      font-weight: 650;
      transition:
        background-color 150ms ease,
        border-color 150ms ease;
    }
    .cbn-retry:hover {
      background: #fff6ec;
      border-color: #dcb9a0;
    }
    .cbn-retry .cbn-icon {
      width: 13px;
      height: 13px;
    }
    .cbn-inline-error {
      display: flex;
      flex-direction: column;
      gap: 7px;
      margin-top: 10px;
      padding-top: 9px;
      border-top: 1px dashed #e8d4c4;
    }
    .cbn-stopped {
      display: flex;
      align-items: center;
      gap: 5px;
      color: var(--cbn-muted);
      font-size: 11.5px;
    }
    .cbn-stopped::before {
      content: "";
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: var(--cbn-muted-soft);
    }

    /* Sources */
    .cbn-sources {
      width: 100%;
      overflow: hidden;
      border: 1px solid var(--cbn-line);
      border-radius: 12px;
      background: rgba(255, 253, 249, 0.8);
    }
    .cbn-sources summary {
      display: flex;
      align-items: center;
      gap: 7px;
      padding: 9px 11px;
      color: var(--cbn-muted);
      font-size: 11.5px;
      font-weight: 650;
      list-style: none;
      cursor: pointer;
      user-select: none;
    }
    .cbn-sources summary::-webkit-details-marker {
      display: none;
    }
    .cbn-sources summary:hover {
      color: var(--cbn-ink);
    }
    .cbn-sources summary .cbn-icon {
      width: 13px;
      height: 13px;
    }
    .cbn-sources-summary-label {
      flex: 1 1 auto;
    }
    .cbn-sources-chevron {
      transition: transform 180ms ease;
    }
    .cbn-sources[open] .cbn-sources-chevron {
      transform: rotate(180deg);
    }
    .cbn-sources-body {
      padding: 0 11px 4px;
      border-top: 1px solid var(--cbn-line);
    }
    .cbn-source {
      padding: 11px 0;
      border-bottom: 1px solid rgba(233, 225, 212, 0.75);
    }
    .cbn-source:last-child {
      border-bottom: 0;
    }
    .cbn-source-top {
      display: flex;
      align-items: baseline;
      gap: 7px;
    }
    .cbn-source-index {
      flex: 0 0 auto;
      color: var(--cbn-primary-deep);
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 9.5px;
      font-weight: 700;
    }
    .cbn-source-title {
      min-width: 0;
      color: var(--cbn-ink);
      font-size: 12px;
      font-weight: 700;
      line-height: 1.4;
      overflow-wrap: anywhere;
    }
    .cbn-source-chapter {
      margin: 3px 0 0 23px;
      color: var(--cbn-primary-deep);
      font-size: 10.5px;
      font-weight: 650;
      line-height: 1.4;
      overflow-wrap: anywhere;
    }
    .cbn-source-snippet {
      display: -webkit-box;
      -webkit-line-clamp: 3;
      -webkit-box-orient: vertical;
      overflow: hidden;
      margin: 5px 0 0 23px;
      color: var(--cbn-muted);
      font-size: 11.5px;
      line-height: 1.6;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .cbn-source.is-expanded .cbn-source-snippet {
      display: block;
      overflow: visible;
    }
    .cbn-snippet-toggle {
      margin: 5px 0 0 23px;
      padding: 0;
      color: var(--cbn-primary-deep);
      font-size: 10.5px;
      font-weight: 650;
      text-decoration: underline;
      text-underline-offset: 2px;
    }

    /* Loading and fatal states */
    .cbn-skeleton {
      display: flex;
      flex-direction: column;
      gap: 13px;
      padding-top: 2px;
    }
    .cbn-skeleton-row {
      display: flex;
    }
    .cbn-skeleton-row.is-right {
      justify-content: flex-end;
    }
    .cbn-skeleton-bubble {
      width: 84%;
      height: 62px;
      border-radius: 14px;
      background: linear-gradient(90deg, #ece4d7 25%, #f8f3ea 37%, #ece4d7 63%);
      background-size: 400% 100%;
      animation: cbn-shimmer 1.45s ease infinite;
    }
    .cbn-skeleton-row.is-right .cbn-skeleton-bubble {
      width: 60%;
      height: 38px;
      border-top-right-radius: 5px;
      background: linear-gradient(
        90deg,
        var(--cbn-primary-soft) 25%,
        rgba(255, 255, 255, 0.72) 37%,
        var(--cbn-primary-soft) 63%
      );
      background-size: 400% 100%;
    }
    .cbn-loading-caption {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 8px;
      margin-top: 18px;
      color: var(--cbn-muted);
      font-size: 11.5px;
    }
    .cbn-spinner {
      width: 14px;
      height: 14px;
      border: 2px solid #ddd3c4;
      border-top-color: var(--cbn-primary);
      border-radius: 50%;
      animation: cbn-spin 800ms linear infinite;
    }
    .cbn-state-card {
      max-width: 284px;
      margin: 30px auto;
      padding: 24px 18px 20px;
      text-align: center;
      border: 1px solid var(--cbn-line);
      border-radius: 16px;
      background: var(--cbn-paper);
      box-shadow: 0 12px 30px -24px rgba(31, 25, 18, 0.35);
    }
    .cbn-state-icon {
      width: 44px;
      height: 44px;
      margin: 0 auto 12px;
      display: grid;
      place-items: center;
      border-radius: 14px;
      color: var(--cbn-danger);
      background: #fff2e6;
      font-size: 19px;
      font-weight: 700;
    }
    .cbn-state-title {
      margin: 0;
      color: var(--cbn-ink);
      font-size: 14px;
      font-weight: 700;
    }
    .cbn-state-text {
      margin: 6px 0 0;
      color: var(--cbn-muted);
      font-size: 12px;
      line-height: 1.6;
      overflow-wrap: anywhere;
    }
    .cbn-state-button {
      margin-top: 15px;
      padding: 8px 16px;
      border-radius: 10px;
      color: var(--cbn-on-primary);
      background: linear-gradient(145deg, var(--cbn-primary), var(--cbn-primary-deep));
      font-size: 12px;
      font-weight: 700;
      box-shadow: 0 7px 16px -10px var(--cbn-primary-mist);
    }
    .cbn-state-button:hover {
      filter: brightness(1.04);
    }

    /* Composer */
    .cbn-composer-area {
      flex: 0 0 auto;
      padding: 10px 12px 7px;
      background: linear-gradient(180deg, rgba(250, 246, 238, 0), var(--cbn-paper) 24%);
      border-top: 1px solid var(--cbn-line);
    }
    .cbn-confirm {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      margin-bottom: 8px;
      padding: 7px 8px 7px 11px;
      border: 1px solid #eedfc8;
      border-radius: 11px;
      background: #fff9ef;
      color: var(--cbn-ink-soft);
      font-size: 11.5px;
      animation: cbn-message-in 180ms ease both;
    }
    .cbn-confirm-actions {
      display: flex;
      gap: 5px;
      flex: 0 0 auto;
    }
    .cbn-confirm-button {
      padding: 4px 8px;
      border-radius: 7px;
      color: var(--cbn-muted);
      font-size: 11px;
      font-weight: 650;
    }
    .cbn-confirm-button:hover {
      background: rgba(33, 29, 24, 0.06);
      color: var(--cbn-ink);
    }
    .cbn-confirm-button.is-danger {
      color: #9a3412;
      background: #ffefe3;
    }
    .cbn-confirm-button.is-danger:hover {
      background: #ffe5d3;
    }
    .cbn-composer {
      display: flex;
      flex-direction: column;
      gap: 3px;
      padding: 7px 8px 6px 12px;
      border: 1px solid var(--cbn-line-strong);
      border-radius: 16px;
      background: var(--cbn-paper-strong);
      box-shadow:
        0 2px 5px rgba(31, 25, 18, 0.035),
        inset 0 1px 0 #ffffff;
      transition:
        border-color 160ms ease,
        box-shadow 160ms ease;
    }
    .cbn-composer:focus-within {
      border-color: var(--cbn-primary);
      box-shadow:
        0 0 0 3px var(--cbn-primary-soft),
        0 4px 12px -8px rgba(31, 25, 18, 0.18);
    }
    .cbn-input-row {
      display: flex;
      align-items: flex-end;
      gap: 7px;
    }
    .cbn-input {
      flex: 1 1 auto;
      width: 100%;
      min-width: 0;
      min-height: 27px;
      max-height: 112px;
      padding: 5px 0 4px;
      border: 0;
      outline: 0;
      resize: none;
      overflow-y: auto;
      background: transparent;
      color: var(--cbn-ink);
      font-size: 13.5px;
      line-height: 1.55;
      scrollbar-width: thin;
      scrollbar-color: #d7cdbd transparent;
    }
    .cbn-input::placeholder {
      color: #7b7163;
      opacity: 1;
    }
    .cbn-root .cbn-input:focus-visible {
      outline: none;
    }
    .cbn-input:disabled {
      color: var(--cbn-muted);
    }
    .cbn-composer-actions {
      display: flex;
      align-items: center;
      gap: 5px;
      padding-bottom: 1px;
      flex: 0 0 auto;
    }
    .cbn-send {
      width: 37px;
      height: 37px;
      border-radius: 12px;
      display: grid;
      place-items: center;
      color: var(--cbn-on-primary);
      background:
        radial-gradient(120% 120% at 20% 0%, rgba(255, 255, 255, 0.2), transparent 50%),
        linear-gradient(145deg, var(--cbn-primary), var(--cbn-primary-deep));
      box-shadow: 0 7px 15px -10px var(--cbn-primary-mist);
      transition:
        opacity 150ms ease,
        transform 150ms ease,
        background-color 150ms ease;
    }
    .cbn-send:hover:not(:disabled) {
      transform: translateY(-1px);
    }
    .cbn-send:active:not(:disabled) {
      transform: scale(0.95);
    }
    .cbn-send:disabled {
      color: #9b9183;
      background: #eee8dd;
      box-shadow: none;
      opacity: 0.8;
    }
    .cbn-send .cbn-icon {
      width: 17px;
      height: 17px;
      transform: translateX(1px);
    }
    .cbn-stop {
      width: 37px;
      height: 37px;
      border-radius: 12px;
      display: grid;
      place-items: center;
      color: #9a3412;
      border: 1px solid #eed5c2;
      background: #fff7ef;
      transition: background-color 150ms ease;
    }
    .cbn-stop:hover {
      background: #ffefe1;
    }
    .cbn-stop .cbn-icon {
      width: 15px;
      height: 15px;
    }
    .cbn-compose-meta {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      padding: 0 2px 1px;
      color: var(--cbn-muted-soft);
      font-size: 10px;
      line-height: 1.3;
    }
    .cbn-compose-hint {
      min-width: 0;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .cbn-counter {
      flex: 0 0 auto;
      font-variant-numeric: tabular-nums;
      transition: color 160ms ease;
    }
    .cbn-counter.is-near {
      color: #a16207;
      font-weight: 650;
    }
    .cbn-counter.is-max {
      color: #9a3412;
      font-weight: 700;
    }
    .cbn-footer {
      flex: 0 0 auto;
      padding: 1px 0 9px;
      background: var(--cbn-paper);
      color: #756b5c;
      font-size: 9.5px;
      line-height: 1.4;
      letter-spacing: 0.055em;
      text-align: center;
    }

    @keyframes cbn-launcher-in {
      from {
        opacity: 0;
        transform: translateY(16px) scale(0.82);
      }
      to {
        opacity: 1;
        transform: translateY(0) scale(1);
      }
    }
    @keyframes cbn-pulse-ring {
      0% {
        transform: scale(0.92);
        opacity: 0.32;
      }
      65% {
        transform: scale(1.32);
        opacity: 0;
      }
      100% {
        transform: scale(1.32);
        opacity: 0;
      }
    }
    @keyframes cbn-panel-in {
      from {
        opacity: 0;
        transform: translateY(10px) scale(0.965);
      }
      to {
        opacity: 1;
        transform: translateY(0) scale(1);
      }
    }
    @keyframes cbn-message-in {
      from {
        opacity: 0;
        transform: translateY(6px);
      }
      to {
        opacity: 1;
        transform: translateY(0);
      }
    }
    @keyframes cbn-typing {
      0%,
      60%,
      100% {
        transform: translateY(0);
        opacity: 0.45;
      }
      30% {
        transform: translateY(-3px);
        opacity: 1;
      }
    }
    @keyframes cbn-caret {
      0%,
      49% {
        opacity: 1;
      }
      50%,
      100% {
        opacity: 0;
      }
    }
    @keyframes cbn-spin {
      to {
        transform: rotate(360deg);
      }
    }
    @keyframes cbn-shimmer {
      0% {
        background-position: 100% 0;
      }
      100% {
        background-position: -100% 0;
      }
    }

    @media (max-width: 520px) {
      .cbn-root .cbn-panel {
        top: 0;
        right: 0;
        bottom: 0;
        left: 0;
        width: 100%;
        height: 100vh;
        height: 100dvh;
        max-height: none;
        border: 0;
        border-radius: 0;
        box-shadow: none;
        transform-origin: center;
      }
      .cbn-root.is-open .cbn-launcher {
        display: none;
      }
      .cbn-header {
        padding-top: calc(14px + env(safe-area-inset-top, 0px));
        padding-left: calc(16px + env(safe-area-inset-left, 0px));
        padding-right: calc(16px + env(safe-area-inset-right, 0px));
      }
      .cbn-thread {
        padding-left: calc(16px + env(safe-area-inset-left, 0px));
        padding-right: calc(16px + env(safe-area-inset-right, 0px));
        padding-bottom: calc(10px + env(safe-area-inset-bottom, 0px));
      }
      .cbn-composer-area {
        padding-left: calc(12px + env(safe-area-inset-left, 0px));
        padding-right: calc(12px + env(safe-area-inset-right, 0px));
      }
      .cbn-footer {
        padding-bottom: calc(9px + env(safe-area-inset-bottom, 0px));
      }
      .cbn-compose-hint {
        display: none;
      }
      .cbn-msg-col {
        max-width: 92%;
      }
    }

    @media (prefers-reduced-motion: reduce) {
      .cbn-root *,
      .cbn-root *::before,
      .cbn-root *::after {
        animation-duration: 1ms !important;
        animation-iteration-count: 1 !important;
        transition-duration: 1ms !important;
        scroll-behavior: auto !important;
      }
    }

    @media (prefers-contrast: more) {
      .cbn-root {
        --cbn-line: #c9bda9;
        --cbn-line-strong: #b9ab95;
        --cbn-muted: #514a40;
        --cbn-muted-soft: #5d5549;
      }
      .cbn-msg-assistant .cbn-bubble,
      .cbn-composer {
        border-width: 1.5px;
      }
    }
  `;

  ICON_DEFS = {
    chat: {
      paths: [
        'M21 11.5a8.5 8.5 0 0 1-8.5 8.5 8.6 8.6 0 0 1-3.8-.9L3 21l1.9-5.7A8.5 8.5 0 0 1 12.5 3 8.5 8.5 0 0 1 21 11.5Z',
        'M8.2 10.4h.01M12 10.4h.01M15.8 10.4h.01'
      ]
    },
    close: {
      paths: ['M18 6 6 18', 'M6 6l12 12']
    },
    send: {
      paths: ['M22 2 11 13', 'M22 2 15 22l-4-9-9-4 20-7Z']
    },
    stop: {
      filled: true,
      paths: ['M7 7h10v10H7z']
    },
    trash: {
      paths: [
        'M3 6h18',
        'M8 6V4.5A1.5 1.5 0 0 1 9.5 3h5A1.5 1.5 0 0 1 16 4.5V6',
        'M19 6l-1 13.5a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19.5L5 6',
        'M10 11v5M14 11v5'
      ]
    },
    retry: {
      paths: ['M3 11a9 9 0 1 1 2.6 6.4', 'M3 4v7h7']
    },
    book: {
      paths: [
        'M4 19.5A2.5 2.5 0 0 1 6.5 17H20',
        'M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2Z',
        'M8 7h8M8 11h6'
      ]
    },
    alert: {
      paths: ['M12 9v4', 'M12 17h.01', 'M10.3 3.9 2.4 18a2 2 0 0 0 1.8 3h15.6a2 2 0 0 0 1.8-3L13.7 3.9a2 2 0 0 0-3.4 0Z']
    },
    chevronDown: {
      paths: ['m6 9 6 6 6-6']
    },
    arrowUpRight: {
      paths: ['M7 17 17 7', 'M7 7h10v10']
    }
  };

  boot();

  function boot() {
    if (document.body) {
      init();
      return;
    }
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', init, { once: true });
    } else {
      window.setTimeout(init, 0);
    }
  }

  function init() {
    if (state.mounted) {
      return;
    }
    try {
      buildWidget();
      restoreVisitor();
      restoreSession();
      restoreMessages();
      updateClearButton();
      updateComposerUI();
      state.mounted = true;
      if (!state.globalBound) {
        state.globalBound = true;
        document.addEventListener('keydown', handleDocumentKeydown, true);
      }
    } catch (error) {
      safeWarn('Could not initialize the widget.');
    }
  }

  /* ---------------------------------------------------------------------- */
  /* Script context and general helpers                                      */
  /* ---------------------------------------------------------------------- */

  function resolveScriptContext() {
    var candidate = document.currentScript;
    var currentKey = candidate ? trimString(candidate.getAttribute('data-key')) : '';

    if (!currentKey) {
      var tagged = document.querySelectorAll('script[data-key]');
      for (var i = tagged.length - 1; i >= 0; i -= 1) {
        var possibleKey = trimString(tagged[i].getAttribute('data-key'));
        if (possibleKey) {
          candidate = tagged[i];
          currentKey = possibleKey;
          break;
        }
      }
    }

    if (!currentKey) {
      safeWarn('Missing required data-key attribute. Chat widget was not started.');
      return null;
    }

    var rawApi = candidate ? trimString(candidate.getAttribute('data-api')) : '';
    var api = '';

    if (rawApi) {
      api = normalizeApiBase(rawApi);
      if (!api) {
        safeWarn('Invalid data-api value. Use an absolute http(s) URL. Chat widget was not started.');
        return null;
      }
    } else {
      var origin = originFromUrl(candidate && candidate.src ? candidate.src : '');
      if (!origin) {
        safeWarn('Could not determine the API origin from the script URL. Add a data-api attribute.');
        return null;
      }
      api = origin;
    }

    return {
      key: currentKey,
      api: api
    };
  }

  function normalizeApiBase(value) {
    try {
      var parsed = new URL(value, window.location.href);
      if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
        return '';
      }
      return (parsed.origin + parsed.pathname).replace(/\/+$/, '');
    } catch (error) {
      return '';
    }
  }

  function originFromUrl(value) {
    if (!value) {
      return '';
    }
    try {
      var parsed = new URL(value, window.location.href);
      if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
        return '';
      }
      return parsed.origin;
    } catch (error) {
      return '';
    }
  }

  function safeWarn(message) {
    try {
      if (window.console && typeof window.console.warn === 'function') {
        window.console.warn('[ChatBetter] ' + message);
      }
    } catch (error) {
      /* no-op */
    }
  }

  function makeElement(tagName, className, text) {
    var node = document.createElement(tagName);
    if (className) {
      node.className = className;
    }
    if (typeof text === 'string') {
      node.textContent = text;
    }
    return node;
  }

  function makeButton(className, label, type) {
    var button = makeElement('button', className);
    button.type = type || 'button';
    if (label) {
      button.setAttribute('aria-label', label);
    }
    return button;
  }

  function makeIcon(name, className) {
    var NS = 'http://www.w3.org/2000/svg';
    var definition = ICON_DEFS[name] || ICON_DEFS.chat;
    var svg = document.createElementNS(NS, 'svg');
    svg.setAttribute('class', 'cbn-icon' + (className ? ' ' + className : ''));
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    svg.setAttribute('fill', definition.filled ? 'currentColor' : 'none');
    svg.setAttribute('stroke', definition.filled ? 'none' : 'currentColor');
    svg.setAttribute('stroke-width', definition.filled ? '0' : '1.8');
    svg.setAttribute('stroke-linecap', 'round');
    svg.setAttribute('stroke-linejoin', 'round');
    for (var i = 0; i < definition.paths.length; i += 1) {
      var path = document.createElementNS(NS, 'path');
      path.setAttribute('d', definition.paths[i]);
      svg.appendChild(path);
    }
    return svg;
  }

  function clearNode(node) {
    while (node.firstChild) {
      node.removeChild(node.firstChild);
    }
  }

  function trimString(value) {
    return typeof value === 'string' ? value.replace(/^\s+|\s+$/g, '') : '';
  }

  function cleanText(value, maxLength) {
    if (typeof value !== 'string') {
      return '';
    }
    var clean = value
      .replace(/\r\n?/g, '\n')
      .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '');
    if (typeof maxLength === 'number' && clean.length > maxLength) {
      clean = clean.slice(0, maxLength);
    }
    return clean;
  }

  function normalizeInlineText(value, maxLength) {
    return cleanText(value, maxLength).replace(/\s+/g, ' ').replace(/^\s+|\s+$/g, '');
  }

  function uid() {
    try {
      if (window.crypto && typeof window.crypto.randomUUID === 'function') {
        return window.crypto.randomUUID();
      }
      if (window.crypto && typeof window.crypto.getRandomValues === 'function') {
        var bytes = new Uint8Array(16);
        window.crypto.getRandomValues(bytes);
        bytes[6] = (bytes[6] & 0x0f) | 0x40;
        bytes[8] = (bytes[8] & 0x3f) | 0x80;
        var hex = [];
        for (var i = 0; i < bytes.length; i += 1) {
          hex.push((bytes[i] + 0x100).toString(16).slice(1));
        }
        return (
          hex.slice(0, 4).join('') +
          '-' +
          hex.slice(4, 6).join('') +
          '-' +
          hex.slice(6, 8).join('') +
          '-' +
          hex.slice(8, 10).join('') +
          '-' +
          hex.slice(10, 16).join('')
        );
      }
    } catch (error) {
      /* fall through */
    }
    return (
      'cbn-' +
      Date.now().toString(36) +
      '-' +
      Math.random().toString(36).slice(2, 10) +
      Math.random().toString(36).slice(2, 10)
    );
  }

  function focusSafely(element) {
    if (!element || typeof element.focus !== 'function') {
      return;
    }
    try {
      element.focus({ preventScroll: true });
    } catch (error) {
      try {
        element.focus();
      } catch (ignored) {
        /* no-op */
      }
    }
  }

  /* ---------------------------------------------------------------------- */
  /* Widget shell                                                            */
  /* ---------------------------------------------------------------------- */

  function buildWidget() {
    var host = document.createElement('div');
    host.id = 'chatbetter-widget-host';
    host.setAttribute('data-chatbetter-widget', '');
    host.style.cssText =
      'display:block!important;position:fixed!important;inset:0!important;' +
      'width:100%!important;height:100%!important;z-index:2147483000!important;' +
      'pointer-events:none!important;visibility:visible!important;opacity:1!important;' +
      'transform:none!important;filter:none!important;overflow:visible!important;' +
      'border:0!important;background:transparent!important;margin:0!important;padding:0!important;';

    (document.body || document.documentElement).appendChild(host);

    var shadow = host.attachShadow({ mode: 'open' });
    var style = document.createElement('style');
    style.setAttribute('data-chatbetter-styles', '');
    style.textContent = WIDGET_CSS;
    shadow.appendChild(style);

    var root = makeElement('div', 'cbn-root cbn-pos-bottom-right');
    root.setAttribute('data-cbn-root', '');
    root.setAttribute('data-position', 'bottom-right');
    root.lang = 'zh-CN';

    var launcher = makeButton('cbn-launcher', '打开智能客服');
    launcher.id = 'cbn-launcher';
    launcher.setAttribute('aria-expanded', 'false');
    launcher.setAttribute('aria-controls', 'cbn-panel');
    launcher.appendChild(makeIcon('chat'));
    var onlineDot = makeElement('span', 'cbn-online-dot');
    onlineDot.setAttribute('aria-hidden', 'true');
    launcher.appendChild(onlineDot);

    var panel = makeElement('section', 'cbn-panel');
    panel.id = 'cbn-panel';
    panel.hidden = true;
    panel.setAttribute('role', 'dialog');
    panel.setAttribute('aria-modal', 'true');
    panel.setAttribute('aria-labelledby', 'cbn-title');
    panel.setAttribute('aria-hidden', 'true');
    panel.tabIndex = -1;

    var header = makeElement('header', 'cbn-header');
    var avatar = makeElement('div', 'cbn-avatar');
    avatar.setAttribute('aria-hidden', 'true');
    var avatarInitial = makeElement('span', 'cbn-avatar-initial', 'C');
    avatar.appendChild(avatarInitial);

    var heading = makeElement('div', 'cbn-heading');
    var title = makeElement('div', 'cbn-title', '智能客服');
    title.id = 'cbn-title';
    var subline = makeElement('div', 'cbn-subline');
    var status = makeElement('span', 'cbn-status');
    var statusDot = makeElement('span', 'cbn-status-dot');
    statusDot.setAttribute('aria-hidden', 'true');
    status.appendChild(statusDot);
    status.appendChild(makeElement('span', '', '在线'));
    var subSeparator = makeElement('span', 'cbn-sub-sep', '·');
    subSeparator.setAttribute('aria-hidden', 'true');
    var subtitle = makeElement('span', 'cbn-subtitle', '正在连接…');
    subline.appendChild(status);
    subline.appendChild(subSeparator);
    subline.appendChild(subtitle);
    heading.appendChild(title);
    heading.appendChild(subline);

    var headerActions = makeElement('div', 'cbn-header-actions');
    var clearButton = makeButton('cbn-icon-button', '清空对话');
    clearButton.hidden = true;
    clearButton.appendChild(makeIcon('trash'));
    var closeButton = makeButton('cbn-icon-button', '关闭对话');
    closeButton.appendChild(makeIcon('close'));
    headerActions.appendChild(clearButton);
    headerActions.appendChild(closeButton);

    header.appendChild(avatar);
    header.appendChild(heading);
    header.appendChild(headerActions);

    var body = makeElement('div', 'cbn-body');
    var thread = makeElement('div', 'cbn-thread');
    thread.id = 'cbn-messages';
    thread.setAttribute('role', 'log');
    thread.setAttribute('aria-live', 'polite');
    thread.setAttribute('aria-relevant', 'additions text');
    thread.setAttribute('aria-label', '对话消息');
    body.appendChild(thread);

    var composerArea = makeElement('div', 'cbn-composer-area');
    var confirmBar = makeElement('div', 'cbn-confirm');
    confirmBar.hidden = true;
    confirmBar.setAttribute('role', 'group');
    confirmBar.setAttribute('aria-label', '清空对话确认');
    confirmBar.appendChild(makeElement('span', '', '清空当前对话？'));
    var confirmActions = makeElement('div', 'cbn-confirm-actions');
    var cancelClear = makeButton('cbn-confirm-button', '取消清空', 'button');
    cancelClear.textContent = '取消';
    var confirmClear = makeButton('cbn-confirm-button is-danger', '确认清空', 'button');
    confirmClear.textContent = '清空';
    confirmActions.appendChild(cancelClear);
    confirmActions.appendChild(confirmClear);
    confirmBar.appendChild(confirmActions);

    var composer = makeElement('form', 'cbn-composer');
    composer.setAttribute('novalidate', '');
    var inputRow = makeElement('div', 'cbn-input-row');
    var label = makeElement('label', 'cbn-sr-only', '输入消息');
    label.setAttribute('for', 'cbn-input');
    var input = makeElement('textarea', 'cbn-input');
    input.id = 'cbn-input';
    input.rows = 1;
    input.maxLength = MAX_MESSAGE_LENGTH;
    input.placeholder = '正在连接…';
    input.autocomplete = 'off';
    input.setAttribute('aria-label', '输入消息');
    input.setAttribute('aria-describedby', 'cbn-compose-meta');
    input.disabled = true;

    var composerActions = makeElement('div', 'cbn-composer-actions');
    var stopButton = makeButton('cbn-stop', '停止生成');
    stopButton.hidden = true;
    stopButton.appendChild(makeIcon('stop'));
    var sendButton = makeButton('cbn-send', '发送消息', 'submit');
    sendButton.disabled = true;
    sendButton.appendChild(makeIcon('send'));
    composerActions.appendChild(stopButton);
    composerActions.appendChild(sendButton);

    inputRow.appendChild(input);
    inputRow.appendChild(composerActions);
    var composeMeta = makeElement('div', 'cbn-compose-meta');
    composeMeta.id = 'cbn-compose-meta';
    var composeHint = makeElement('span', 'cbn-compose-hint', 'Enter 发送 · Shift + Enter 换行');
    var counter = makeElement('span', 'cbn-counter', '0 / 2000');
    composeMeta.appendChild(composeHint);
    composeMeta.appendChild(counter);
    composer.appendChild(inputRow);
    composer.appendChild(composeMeta);
    composerArea.appendChild(confirmBar);
    composerArea.appendChild(composer);

    var footer = makeElement('div', 'cbn-footer', '由 ChatBetter 提供技术支持');

    panel.appendChild(header);
    panel.appendChild(body);
    panel.appendChild(composerArea);
    panel.appendChild(footer);

    root.appendChild(launcher);
    root.appendChild(panel);
    shadow.appendChild(root);

    dom.host = host;
    dom.shadow = shadow;
    dom.root = root;
    dom.launcher = launcher;
    dom.panel = panel;
    dom.avatarInitial = avatarInitial;
    dom.title = title;
    dom.subtitle = subtitle;
    dom.clearButton = clearButton;
    dom.closeButton = closeButton;
    dom.thread = thread;
    dom.confirmBar = confirmBar;
    dom.cancelClear = cancelClear;
    dom.confirmClear = confirmClear;
    dom.composer = composer;
    dom.input = input;
    dom.stopButton = stopButton;
    dom.sendButton = sendButton;
    dom.counter = counter;
    dom.configRetry = null;

    bindWidgetEvents();
  }

  function bindWidgetEvents() {
    dom.launcher.addEventListener('click', openPanel);
    dom.closeButton.addEventListener('click', function () {
      closePanel(true);
    });
    dom.clearButton.addEventListener('click', showClearConfirm);
    dom.cancelClear.addEventListener('click', function () {
      hideClearConfirm(true);
    });
    dom.confirmClear.addEventListener('click', function () {
      clearConversation();
    });
    dom.sendButton.addEventListener('click', function (event) {
      event.preventDefault();
      submitComposer();
    });
    dom.stopButton.addEventListener('click', stopActiveRequest);
    dom.composer.addEventListener('submit', function (event) {
      event.preventDefault();
      submitComposer();
    });
    dom.input.addEventListener('input', handleInput);
    dom.input.addEventListener('keydown', handleInputKeydown);
    dom.panel.addEventListener('keydown', handlePanelKeydown);
  }

  /* ---------------------------------------------------------------------- */
  /* Open, close and focus management                                        */
  /* ---------------------------------------------------------------------- */

  function openPanel() {
    if (state.isOpen) {
      return;
    }
    state.isOpen = true;
    state.confirmVisible = false;
    dom.confirmBar.hidden = true;
    dom.root.classList.add('is-open');
    dom.panel.hidden = false;
    dom.panel.setAttribute('aria-hidden', 'false');
    dom.launcher.setAttribute('aria-expanded', 'true');

    if (state.configStatus === 'idle') {
      loadConfig();
    } else if (state.configStatus === 'ready') {
      scrollThreadToBottom();
    }

    window.requestAnimationFrame(function () {
      if (!state.isOpen) {
        return;
      }
      if (state.configStatus === 'ready') {
        focusSafely(dom.input);
        scrollThreadToBottom();
      } else if (state.configStatus === 'error' && dom.configRetry) {
        focusSafely(dom.configRetry);
      } else {
        focusSafely(dom.panel);
      }
    });
  }

  function closePanel(returnFocus) {
    if (!state.isOpen) {
      return;
    }
    state.isOpen = false;
    hideClearConfirm(false);
    dom.root.classList.remove('is-open');
    dom.panel.hidden = true;
    dom.panel.setAttribute('aria-hidden', 'true');
    dom.launcher.setAttribute('aria-expanded', 'false');
    if (returnFocus !== false) {
      focusSafely(dom.launcher);
    }
  }

  function handleDocumentKeydown(event) {
    if (!state.isOpen) {
      return;
    }
    if (event.key !== 'Escape' && event.key !== 'Esc') {
      return;
    }
    if (state.confirmVisible) {
      hideClearConfirm(true);
    } else {
      closePanel(true);
    }
    event.preventDefault();
    event.stopPropagation();
  }

  function handlePanelKeydown(event) {
    if (event.key !== 'Tab' || !state.isOpen) {
      return;
    }
    var focusable = getFocusableElements();
    if (!focusable.length) {
      event.preventDefault();
      focusSafely(dom.panel);
      return;
    }
    var active = dom.shadow.activeElement;
    var index = focusable.indexOf(active);
    var first = focusable[0];
    var last = focusable[focusable.length - 1];

    if (index === -1) {
      event.preventDefault();
      focusSafely(event.shiftKey ? last : first);
      return;
    }
    if (event.shiftKey && index === 0) {
      event.preventDefault();
      focusSafely(last);
      return;
    }
    if (!event.shiftKey && index === focusable.length - 1) {
      event.preventDefault();
      focusSafely(first);
    }
  }

  function getFocusableElements() {
    var selector =
      'button:not([disabled]):not([hidden]), textarea:not([disabled]), summary, ' +
      '[tabindex]:not([tabindex="-1"])';
    var nodes = dom.panel.querySelectorAll(selector);
    var result = [];
    for (var i = 0; i < nodes.length; i += 1) {
      var node = nodes[i];
      if (node.hidden || node.getAttribute('aria-hidden') === 'true') {
        continue;
      }
      if (node.getClientRects().length === 0) {
        continue;
      }
      result.push(node);
    }
    return result;
  }

  /* ---------------------------------------------------------------------- */
  /* Config loading                                                          */
  /* ---------------------------------------------------------------------- */

  function loadConfig() {
    if (state.configStatus === 'loading') {
      return;
    }
    if (typeof window.fetch !== 'function') {
      state.configStatus = 'error';
      showConfigError('当前浏览器版本过低，无法加载在线客服。请升级浏览器后重试。');
      return;
    }

    state.configStatus = 'loading';
    state.configError = '';
    var attempt = ++state.configAttempt;
    renderConfigLoading();

    var request = fetchConfig(attempt);
    if (request && typeof request.catch === 'function') {
      request.catch(function () {
        if (attempt === state.configAttempt && state.configStatus === 'loading') {
          state.configStatus = 'error';
          showConfigError('暂时无法加载客服配置，请稍后重试。');
        }
      });
    }
  }

  async function fetchConfig(attempt) {
    var controller = createAbortController();
    var timeoutId = null;
    var timedOut = false;

    if (controller) {
      timeoutId = window.setTimeout(function () {
        timedOut = true;
        abortController(controller);
      }, CONNECT_TIMEOUT_MS);
    }

    try {
      var response = await window.fetch(
        API_BASE + '/api/v1/public/embed/' + encodeURIComponent(PUBLIC_KEY) + '/config',
        {
          method: 'GET',
          credentials: 'omit',
          cache: 'no-store',
          headers: { Accept: 'application/json' },
          signal: controller ? controller.signal : undefined
        }
      );

      if (attempt !== state.configAttempt) {
        return;
      }

      if (!response.ok) {
        var configError = new Error('Config request failed');
        configError.status = response.status;
        throw configError;
      }

      var raw = await response.json();
      if (attempt !== state.configAttempt) {
        return;
      }
      applyConfig(raw);
    } catch (error) {
      if (attempt !== state.configAttempt) {
        return;
      }
      if (timedOut || isAbortError(error)) {
        showConfigError('连接超时，请检查网络后重试。');
      } else {
        showConfigError(configFailureMessage(error));
      }
    } finally {
      if (timeoutId) {
        window.clearTimeout(timeoutId);
      }
    }
  }

  function configFailureMessage(error) {
    var status = error && error.status;
    if (status === 404) {
      return '客服配置不存在，请检查 data-key 是否正确。';
    }
    if (status === 403) {
      return '当前站点尚未获准使用该客服组件。';
    }
    if (status === 429) {
      return '请求过于频繁，请稍后再试。';
    }
    if (status >= 500) {
      return '客服服务暂时不可用，请稍后重试。';
    }
    return '暂时无法连接客服服务，请检查网络后重试。';
  }

  function renderConfigLoading() {
    state.configError = '';
    dom.root.classList.add('is-loading');
    dom.title.textContent = '智能客服';
    dom.subtitle.textContent = '正在连接…';
    dom.avatarInitial.textContent = 'C';
    dom.input.placeholder = '正在连接…';
    clearNode(dom.thread);
    dom.thread.setAttribute('aria-busy', 'true');
    dom.thread.scrollTop = 0;

    var skeleton = makeElement('div', 'cbn-skeleton');
    skeleton.setAttribute('aria-hidden', 'true');
    var rowOne = makeElement('div', 'cbn-skeleton-row');
    rowOne.appendChild(makeElement('div', 'cbn-skeleton-bubble'));
    var rowTwo = makeElement('div', 'cbn-skeleton-row is-right');
    rowTwo.appendChild(makeElement('div', 'cbn-skeleton-bubble'));
    var rowThree = makeElement('div', 'cbn-skeleton-row');
    rowThree.appendChild(makeElement('div', 'cbn-skeleton-bubble'));
    skeleton.appendChild(rowOne);
    skeleton.appendChild(rowTwo);
    skeleton.appendChild(rowThree);
    dom.thread.appendChild(skeleton);

    var caption = makeElement('div', 'cbn-loading-caption');
    caption.setAttribute('role', 'status');
    caption.appendChild(makeElement('span', 'cbn-spinner'));
    caption.appendChild(makeElement('span', '', '正在连接智能助理…'));
    dom.thread.appendChild(caption);
    updateComposerUI();
    updateClearButton();
  }

  function showConfigError(message) {
    state.configStatus = 'error';
    state.configError = cleanText(message, 300) || '暂时无法连接客服服务。';
    dom.root.classList.remove('is-loading');
    dom.title.textContent = '暂时无法连接';
    dom.subtitle.textContent = '请稍后重试';
    dom.avatarInitial.textContent = '!';
    dom.input.placeholder = '客服暂时不可用';
    clearNode(dom.thread);
    dom.thread.setAttribute('aria-busy', 'false');
    dom.thread.scrollTop = 0;

    var card = makeElement('div', 'cbn-state-card');
    card.setAttribute('role', 'alert');
    var icon = makeElement('div', 'cbn-state-icon', '!');
    icon.setAttribute('aria-hidden', 'true');
    var title = makeElement('h3', 'cbn-state-title', '暂时无法连接');
    var text = makeElement('p', 'cbn-state-text', state.configError);
    var retry = makeButton('cbn-state-button', '重新加载客服', 'button');
    retry.textContent = '重新加载';
    retry.addEventListener('click', function () {
      loadConfig();
    });
    card.appendChild(icon);
    card.appendChild(title);
    card.appendChild(text);
    card.appendChild(retry);
    dom.thread.appendChild(card);
    dom.configRetry = retry;
    updateComposerUI();
    updateClearButton();

    if (state.isOpen) {
      window.setTimeout(function () {
        if (state.isOpen && state.configStatus === 'error') {
          focusSafely(retry);
        }
      }, 40);
    }
  }

  function applyConfig(raw) {
    var config = normalizeConfig(raw);
    state.config = config;
    state.suggestions = config.suggestions;
    state.configStatus = 'ready';
    state.configError = '';
    dom.root.classList.remove('is-loading');
    dom.root.lang = config.locale;
    setTheme(config.primaryColor);
    setPosition(config.position);

    dom.title.textContent = config.title;
    dom.subtitle.textContent = config.tenantName;
    dom.avatarInitial.textContent = initialOf(config.tenantName || config.title);
    dom.launcher.setAttribute('aria-label', '打开' + config.title + '智能客服');
    dom.input.placeholder = '输入您的问题…';
    updateComposerUI();
    updateClearButton();
    renderConversation({ forceBottom: true, animateWelcome: true });

    if (state.isOpen) {
      window.setTimeout(function () {
        if (state.isOpen && state.configStatus === 'ready') {
          focusSafely(dom.input);
        }
      }, 40);
    }
  }

  function normalizeConfig(raw) {
    var source = raw && typeof raw === 'object' ? raw : {};
    var title = normalizeInlineText(source.title, 80) || '在线客服';
    var tenantName = normalizeInlineText(source.tenantName, 80) || title;
    var welcomeMessage =
      cleanText(source.welcomeMessage, 600).replace(/^\s+|\s+$/g, '') ||
      '你好！我是智能助理，有什么可以帮您？';
    var primaryColor = normalizeHex(source.primaryColor) || '#4f46e5';
    var position = normalizePosition(source.position);
    var locale = typeof source.locale === 'string' && /^[a-zA-Z-]{2,20}$/.test(source.locale)
      ? source.locale
      : 'zh-CN';
    var suggestions = [];

    if (Array.isArray(source.suggestions)) {
      for (var i = 0; i < source.suggestions.length && suggestions.length < 5; i += 1) {
        var suggestion = normalizeInlineText(source.suggestions[i], 120);
        if (suggestion && suggestions.indexOf(suggestion) === -1) {
          suggestions.push(suggestion);
        }
      }
    }

    return {
      title: title,
      tenantName: tenantName,
      welcomeMessage: welcomeMessage,
      primaryColor: primaryColor,
      position: position,
      locale: locale,
      suggestions: suggestions
    };
  }

  function setPosition(position) {
    var positions = {
      BOTTOM_RIGHT: 'cbn-pos-bottom-right',
      BOTTOM_LEFT: 'cbn-pos-bottom-left',
      TOP_RIGHT: 'cbn-pos-top-right',
      TOP_LEFT: 'cbn-pos-top-left'
    };
    var classes = ['cbn-pos-bottom-right', 'cbn-pos-bottom-left', 'cbn-pos-top-right', 'cbn-pos-top-left'];
    for (var i = 0; i < classes.length; i += 1) {
      dom.root.classList.remove(classes[i]);
    }
    dom.root.classList.add(positions[position]);
    dom.root.setAttribute('data-position', position.toLowerCase().replace(/_/g, '-'));
  }

  function normalizePosition(value) {
    var position = typeof value === 'string' ? value.toUpperCase().replace(/-/g, '_') : '';
    if (
      position === 'BOTTOM_LEFT' ||
      position === 'TOP_RIGHT' ||
      position === 'TOP_LEFT' ||
      position === 'BOTTOM_RIGHT'
    ) {
      return position;
    }
    return 'BOTTOM_RIGHT';
  }

  function setTheme(primaryColor) {
    var hex = normalizeHex(primaryColor) || '#4f46e5';
    var rgb = hexToRgb(hex);
    var deep = mixHex(hex, '#16120e', 0.22);
    var onPrimary = contrastRatio(rgb, [255, 255, 255]) >= contrastRatio(rgb, [33, 29, 24])
      ? '#ffffff'
      : '#1b1712';
    dom.root.style.setProperty('--cbn-primary', hex);
    dom.root.style.setProperty('--cbn-primary-deep', deep);
    dom.root.style.setProperty('--cbn-on-primary', onPrimary);
    dom.root.style.setProperty('--cbn-primary-soft', 'rgba(' + rgb[0] + ', ' + rgb[1] + ', ' + rgb[2] + ', 0.1)');
    dom.root.style.setProperty('--cbn-primary-mist', 'rgba(' + rgb[0] + ', ' + rgb[1] + ', ' + rgb[2] + ', 0.2)');
    dom.root.style.setProperty('--cbn-focus', deep);
  }

  function initialOf(value) {
    var clean = normalizeInlineText(value, 80);
    if (!clean) {
      return 'AI';
    }
    var characters = Array.from(clean);
    return (characters[0] || 'A').toUpperCase();
  }

  function normalizeHex(value) {
    if (typeof value !== 'string') {
      return '';
    }
    var hex = value.replace(/^\s+|\s+$/g, '');
    if (!/^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/.test(hex)) {
      return '';
    }
    if (hex.length === 4) {
      hex =
        '#' +
        hex.charAt(1) +
        hex.charAt(1) +
        hex.charAt(2) +
        hex.charAt(2) +
        hex.charAt(3) +
        hex.charAt(3);
    }
    return hex.toLowerCase();
  }

  function hexToRgb(hex) {
    return [
      parseInt(hex.slice(1, 3), 16),
      parseInt(hex.slice(3, 5), 16),
      parseInt(hex.slice(5, 7), 16)
    ];
  }

  function mixHex(hex, targetHex, amount) {
    var a = hexToRgb(hex);
    var b = hexToRgb(targetHex);
    var mixed = [];
    for (var i = 0; i < 3; i += 1) {
      mixed.push(Math.round(a[i] + (b[i] - a[i]) * amount));
    }
    return (
      '#' +
      mixed
        .map(function (channel) {
          return ('0' + channel.toString(16)).slice(-2);
        })
        .join('')
    );
  }

  function relativeLuminance(rgb) {
    var channels = rgb.map(function (value) {
      var channel = value / 255;
      return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    });
    return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
  }

  function contrastRatio(rgbA, rgbB) {
    var a = relativeLuminance(rgbA);
    var b = relativeLuminance(rgbB);
    var lighter = Math.max(a, b);
    var darker = Math.min(a, b);
    return (lighter + 0.05) / (darker + 0.05);
  }

  /* ---------------------------------------------------------------------- */
  /* Persistence                                                             */
  /* ---------------------------------------------------------------------- */

  function storageGet(area, key) {
    try {
      var storage = window[area];
      if (!storage) {
        return null;
      }
      return storage.getItem(key);
    } catch (error) {
      return null;
    }
  }

  function storageSet(area, key, value) {
    try {
      var storage = window[area];
      if (!storage) {
        return false;
      }
      storage.setItem(key, value);
      return true;
    } catch (error) {
      return false;
    }
  }

  function storageRemove(area, key) {
    try {
      var storage = window[area];
      if (storage) {
        storage.removeItem(key);
      }
    } catch (error) {
      /* no-op */
    }
  }

  function restoreVisitor() {
    var stored = storageGet('localStorage', VISITOR_KEY);
    if (typeof stored === 'string' && stored.length > 0 && stored.length <= 128) {
      state.visitorId = stored;
      return;
    }
    state.visitorId = uid();
    storageSet('localStorage', VISITOR_KEY, state.visitorId);
  }

  function sessionMapKey() {
    return SESSION_MAP_PREFIX + PUBLIC_KEY;
  }

  function readSessionMap() {
    var raw = storageGet('localStorage', SESSION_KEY);
    if (!raw) {
      return {};
    }
    try {
      var parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return parsed;
      }
    } catch (error) {
      /* ignore malformed storage */
    }
    return {};
  }

  function restoreSession() {
    var map = readSessionMap();
    var mapKey = sessionMapKey();
    if (Object.prototype.hasOwnProperty.call(map, mapKey) && typeof map[mapKey] === 'string') {
      var id = map[mapKey];
      if (id.length > 0 && id.length <= 128) {
        state.sessionId = id;
      }
    }
  }

  function saveSessionId(sessionId) {
    if (typeof sessionId !== 'string' || sessionId.length === 0 || sessionId.length > 128) {
      return;
    }
    state.sessionId = sessionId;
    var map = readSessionMap();
    map[sessionMapKey()] = sessionId;

    var keys = Object.keys(map);
    if (keys.length > 12) {
      for (var i = 0; i < keys.length - 12; i += 1) {
        if (keys[i] !== sessionMapKey()) {
          delete map[keys[i]];
        }
      }
    }
    storageSet('localStorage', SESSION_KEY, JSON.stringify(map));
  }

  function clearStoredSession() {
    state.sessionId = null;
    var map = readSessionMap();
    var mapKey = sessionMapKey();
    if (Object.prototype.hasOwnProperty.call(map, mapKey)) {
      delete map[mapKey];
    }
    if (Object.keys(map).length === 0) {
      storageRemove('localStorage', SESSION_KEY);
    } else {
      storageSet('localStorage', SESSION_KEY, JSON.stringify(map));
    }
  }

  function restoreMessages() {
    var raw = storageGet('sessionStorage', MESSAGES_KEY);
    if (!raw) {
      return;
    }
    try {
      var parsed = JSON.parse(raw);
      if (!Array.isArray(parsed)) {
        return;
      }
      var restored = [];
      for (var i = 0; i < parsed.length && restored.length < MAX_STORED_MESSAGES; i += 1) {
        var message = normalizeStoredMessage(parsed[i]);
        if (message) {
          restored.push(message);
        }
      }
      state.messages = restored.slice(-MAX_STORED_MESSAGES);
    } catch (error) {
      state.messages = [];
    }
  }

  function normalizeStoredMessage(raw) {
    if (!raw || typeof raw !== 'object') {
      return null;
    }
    var role = raw.role === 'user' ? 'user' : raw.role === 'assistant' ? 'assistant' : '';
    if (!role) {
      return null;
    }
    var text = cleanText(raw.text, role === 'user' ? MAX_MESSAGE_LENGTH : MAX_ANSWER_LENGTH);
    if (!text && role === 'user') {
      return null;
    }
    if (role === 'user') {
      return {
        id: typeof raw.id === 'string' && raw.id ? raw.id.slice(0, 80) : uid(),
        role: 'user',
        text: text,
        status: 'done',
        sources: []
      };
    }

    var status =
      raw.status === 'error' || raw.status === 'stopped' || raw.status === 'done'
        ? raw.status
        : 'done';
    if (!text && status === 'done') {
      return null;
    }
    return {
      id: typeof raw.id === 'string' && raw.id ? raw.id.slice(0, 80) : uid(),
      role: 'assistant',
      text: text,
      status: status,
      sources: normalizeSources(raw.sources),
      errorCode: status === 'error' ? normalizeInlineText(raw.errorCode, 80) : '',
      errorMessage:
        status === 'error'
          ? normalizeInlineText(raw.errorMessage, 300) || '回答生成失败，请稍后重试。'
          : '',
      retryText: status === 'error' ? cleanText(raw.retryText, MAX_MESSAGE_LENGTH) : ''
    };
  }

  function persistMessages() {
    var stored = [];
    for (var i = 0; i < state.messages.length; i += 1) {
      var message = state.messages[i];
      if (!message || message.status === 'streaming') {
        continue;
      }
      if (message.role === 'user') {
        stored.push({
          id: message.id,
          role: 'user',
          text: cleanText(message.text, MAX_MESSAGE_LENGTH),
          status: 'done'
        });
      } else if (message.role === 'assistant' && (message.text || message.status === 'error')) {
        stored.push({
          id: message.id,
          role: 'assistant',
          text: cleanText(message.text, MAX_ANSWER_LENGTH),
          status: message.status,
          sources: normalizeSources(message.sources),
          errorCode: message.status === 'error' ? normalizeInlineText(message.errorCode, 80) : '',
          errorMessage:
            message.status === 'error'
              ? normalizeInlineText(message.errorMessage, 300)
              : '',
          retryText:
            message.status === 'error'
              ? cleanText(message.retryText || '', MAX_MESSAGE_LENGTH)
              : ''
        });
      }
    }

    stored = stored.slice(-MAX_STORED_MESSAGES);
    if (stored.length === 0) {
      storageRemove('sessionStorage', MESSAGES_KEY);
      return;
    }
    var serialized = JSON.stringify(stored);
    if (!storageSet('sessionStorage', MESSAGES_KEY, serialized) && stored.length > 10) {
      storageSet('sessionStorage', MESSAGES_KEY, JSON.stringify(stored.slice(-10)));
    }
  }

  /* ---------------------------------------------------------------------- */
  /* Conversation rendering                                                  */
  /* ---------------------------------------------------------------------- */

  function renderConversation(options) {
    if (state.configStatus !== 'ready' || !state.config) {
      return;
    }
    var settings = options || {};
    var wasNearBottom = settings.forceBottom ? true : isThreadNearBottom();
    var previousScrollTop = dom.thread.scrollTop;
    var animateIds = settings.animateIds || [];
    clearNode(dom.thread);
    dom.thread.setAttribute('aria-busy', state.isStreaming ? 'true' : 'false');

    var hasUserMessage = containsUserMessage();
    var welcome = buildWelcome(!hasUserMessage, settings.animateWelcome);
    dom.thread.appendChild(welcome);

    for (var i = 0; i < state.messages.length; i += 1) {
      var message = state.messages[i];
      var animate = animateIds.indexOf(message.id) !== -1;
      dom.thread.appendChild(buildMessage(message, animate));
    }

    if (wasNearBottom) {
      scheduleThreadScroll(true);
    } else if (!settings.forceBottom) {
      dom.thread.scrollTop = previousScrollTop;
    }
  }

  function containsUserMessage() {
    for (var i = 0; i < state.messages.length; i += 1) {
      if (state.messages[i].role === 'user') {
        return true;
      }
    }
    return false;
  }

  function buildWelcome(showSuggestions, animate) {
    var card = makeElement('section', 'cbn-welcome' + (animate ? ' cbn-msg-enter' : ''));
    card.setAttribute('aria-label', '欢迎消息');
    var top = makeElement('div', 'cbn-welcome-top');
    var mark = makeElement('div', 'cbn-welcome-mark', '✦');
    mark.setAttribute('aria-hidden', 'true');
    var copy = makeElement('div', 'cbn-welcome-copy');
    var kicker = makeElement('p', 'cbn-welcome-kicker', '智能助理');
    var text = makeElement('p', 'cbn-welcome-text', state.config.welcomeMessage);
    copy.appendChild(kicker);
    copy.appendChild(text);
    top.appendChild(mark);
    top.appendChild(copy);
    card.appendChild(top);

    if (showSuggestions && state.suggestions.length > 0) {
      var chips = makeElement('div', 'cbn-chips');
      chips.setAttribute('role', 'group');
      chips.setAttribute('aria-label', '推荐问题');
      for (var i = 0; i < state.suggestions.length; i += 1) {
        (function (suggestion) {
          var chip = makeElement('button', 'cbn-chip');
          chip.type = 'button';
          chip.appendChild(makeElement('span', '', suggestion));
          chip.appendChild(makeIcon('arrowUpRight'));
          chip.addEventListener('click', function () {
            if (state.configStatus === 'ready' && !state.isStreaming) {
              sendUserText(suggestion, false);
            }
          });
          chips.appendChild(chip);
        })(state.suggestions[i]);
      }
      card.appendChild(chips);
    }
    return card;
  }

  function buildMessage(message, animate) {
    var row = makeElement(
      'div',
      'cbn-msg cbn-msg-' + message.role + (animate ? ' cbn-msg-enter' : '')
    );
    row.setAttribute('data-message-id', message.id);
    var column = makeElement('div', 'cbn-msg-col');
    var bubble = makeElement('div', 'cbn-bubble');
    bubble.setAttribute('dir', 'auto');

    if (message.role === 'user') {
      var userText = makeElement('p', 'cbn-user-text', message.text);
      bubble.appendChild(userText);
      column.appendChild(bubble);
      row.appendChild(column);
      return row;
    }

    var answer = makeElement('div', 'cbn-answer');
    if (message.text) {
      appendFormattedText(answer, message.text);
      if (message.status === 'streaming') {
        answer.classList.add('is-streaming');
      }
    } else {
      answer.hidden = true;
    }
    bubble.appendChild(answer);

    if (message.status === 'streaming' && !message.text) {
      var typing = makeElement('div', 'cbn-typing');
      typing.setAttribute('aria-label', '正在生成回答');
      for (var dotIndex = 0; dotIndex < 3; dotIndex += 1) {
        typing.appendChild(makeElement('span', 'cbn-typing-dot'));
      }
      var typingLabel = makeElement('span', 'cbn-sr-only', '正在生成回答');
      typing.appendChild(typingLabel);
      bubble.appendChild(typing);
    }

    if (message.status === 'error') {
      if (!message.text) {
        bubble.classList.add('is-error-bubble');
        bubble.appendChild(buildErrorBlock(message, false));
      } else {
        var inlineError = makeElement('div', 'cbn-inline-error');
        inlineError.appendChild(buildErrorBlock(message, true));
        bubble.appendChild(inlineError);
      }
    } else if (message.status === 'stopped') {
      bubble.appendChild(makeElement('div', 'cbn-stopped', '已停止生成'));
    }

    column.appendChild(bubble);

    if (message.sources && message.sources.length > 0 && message.status !== 'streaming') {
      column.appendChild(buildSources(message.sources));
    }

    row.appendChild(column);
    return row;
  }

  function buildErrorBlock(message, compact) {
    var block = makeElement('div', 'cbn-error');
    var head = makeElement('div', 'cbn-error-head');
    head.appendChild(makeIcon('alert'));
    head.appendChild(makeElement('span', '', compact ? '回答中断' : '暂时无法回答'));
    block.appendChild(head);
    block.appendChild(
      makeElement('p', 'cbn-error-message', message.errorMessage || '回答生成失败，请稍后重试。')
    );

    if (message.errorCode) {
      block.appendChild(makeElement('code', 'cbn-error-code', '错误码：' + message.errorCode));
    }

    var retry = makeButton('cbn-retry', '重试这条消息');
    retry.appendChild(makeIcon('retry'));
    retry.appendChild(makeElement('span', '', '重试'));
    retry.disabled = state.isStreaming;
    retry.addEventListener('click', function () {
      retryMessage(message.id);
    });
    block.appendChild(retry);
    return block;
  }

  function buildSources(sources) {
    var details = makeElement('details', 'cbn-sources');
    var summary = makeElement('summary', 'cbn-sources-summary');
    summary.appendChild(makeIcon('book'));
    var label = makeElement(
      'span',
      'cbn-sources-summary-label',
      '参考来源 (' + sources.length + ')'
    );
    summary.appendChild(label);
    summary.appendChild(makeIcon('chevronDown', 'cbn-sources-chevron'));
    details.appendChild(summary);
    summary.addEventListener('click', function () {
      if (!details.open) {
        var wasNearBottom = isThreadNearBottom();
        window.requestAnimationFrame(function () {
          if (wasNearBottom) {
            scrollThreadToBottom();
          }
        });
      }
    });

    var content = makeElement('div', 'cbn-sources-body');
    for (var i = 0; i < sources.length; i += 1) {
      content.appendChild(buildSourceItem(sources[i], i));
    }
    details.appendChild(content);
    return details;
  }

  function buildSourceItem(source, index) {
    var item = makeElement('div', 'cbn-source');
    var top = makeElement('div', 'cbn-source-top');
    top.appendChild(makeElement('span', 'cbn-source-index', padIndex(index + 1)));
    top.appendChild(
      makeElement(
        'span',
        'cbn-source-title',
        source.documentTitle || source.chapterTitle || '未命名文档'
      )
    );
    item.appendChild(top);

    if (source.chapterTitle && source.documentTitle) {
      item.appendChild(makeElement('div', 'cbn-source-chapter', source.chapterTitle));
    }

    if (source.snippet) {
      var snippet = makeElement('p', 'cbn-source-snippet', source.snippet);
      item.appendChild(snippet);
      if (source.snippet.length > 70) {
        var toggle = makeButton('cbn-snippet-toggle', '展开参考片段');
        toggle.textContent = '展开';
        toggle.setAttribute('aria-expanded', 'false');
        toggle.addEventListener('click', function (event) {
          event.preventDefault();
          var wasNearBottom = isThreadNearBottom();
          var expanded = item.classList.toggle('is-expanded');
          toggle.textContent = expanded ? '收起' : '展开';
          toggle.setAttribute('aria-label', expanded ? '收起参考片段' : '展开参考片段');
          toggle.setAttribute('aria-expanded', expanded ? 'true' : 'false');
          if (wasNearBottom) {
            window.requestAnimationFrame(scrollThreadToBottom);
          }
        });
        item.appendChild(toggle);
      }
    }
    return item;
  }

  function padIndex(number) {
    return number < 10 ? '0' + number : String(number);
  }

  function appendFormattedText(container, text) {
    var normalized = cleanText(text, MAX_ANSWER_LENGTH);
    var lines = normalized.split('\n');
    var paragraphLines = [];
    var listItems = [];

    function flushParagraph() {
      if (paragraphLines.length === 0) {
        return;
      }
      var paragraph = makeElement('p');
      for (var i = 0; i < paragraphLines.length; i += 1) {
        if (i > 0) {
          paragraph.appendChild(document.createElement('br'));
        }
        appendInlineFormatting(paragraph, paragraphLines[i]);
      }
      container.appendChild(paragraph);
      paragraphLines = [];
    }

    function flushList() {
      if (listItems.length === 0) {
        return;
      }
      var list = makeElement('ul');
      for (var i = 0; i < listItems.length; i += 1) {
        var item = makeElement('li');
        appendInlineFormatting(item, listItems[i]);
        list.appendChild(item);
      }
      container.appendChild(list);
      listItems = [];
    }

    for (var i = 0; i < lines.length; i += 1) {
      var line = lines[i];
      if (trimString(line) === '') {
        flushParagraph();
        flushList();
        continue;
      }
      var bullet = /^\s{0,3}[-*]\s+(.*)$/.exec(line);
      if (bullet) {
        flushParagraph();
        listItems.push(bullet[1]);
        continue;
      }
      flushList();
      paragraphLines.push(line);
    }
    flushParagraph();
    flushList();
  }

  function appendInlineFormatting(parent, text) {
    var buffer = '';
    var index = 0;

    function flushBuffer() {
      if (buffer) {
        parent.appendChild(document.createTextNode(buffer));
        buffer = '';
      }
    }

    while (index < text.length) {
      if (text.substr(index, 2) === '**') {
        var boldEnd = text.indexOf('**', index + 2);
        if (boldEnd > index + 2) {
          flushBuffer();
          var strong = document.createElement('strong');
          strong.textContent = text.slice(index + 2, boldEnd);
          parent.appendChild(strong);
          index = boldEnd + 2;
          continue;
        }
        if (boldEnd === index + 2) {
          buffer += '**';
          index += 2;
          continue;
        }
      }

      if (text.charAt(index) === '`') {
        var codeEnd = text.indexOf('`', index + 1);
        if (codeEnd > index + 1) {
          flushBuffer();
          var code = document.createElement('code');
          code.textContent = text.slice(index + 1, codeEnd);
          parent.appendChild(code);
          index = codeEnd + 1;
          continue;
        }
      }

      buffer += text.charAt(index);
      index += 1;
    }
    flushBuffer();
  }

  function normalizeSources(rawSources) {
    if (!Array.isArray(rawSources)) {
      return [];
    }
    var sources = [];
    var seen = {};
    for (var i = 0; i < rawSources.length && sources.length < 8; i += 1) {
      var raw = rawSources[i];
      if (!raw || typeof raw !== 'object') {
        continue;
      }
      var documentTitle = normalizeInlineText(raw.documentTitle, 200);
      var chapterTitle = normalizeInlineText(raw.chapterTitle, 200);
      var snippet = cleanText(raw.snippet, 2000).replace(/^\s+|\s+$/g, '');
      if (!documentTitle && !chapterTitle && !snippet) {
        continue;
      }
      var marker = documentTitle + '|' + chapterTitle + '|' + snippet;
      if (seen[marker]) {
        continue;
      }
      seen[marker] = true;
      sources.push({
        documentTitle: documentTitle,
        chapterTitle: chapterTitle,
        snippet: snippet
      });
    }
    return sources;
  }

  function updateStreamingMessage(message) {
    var node = findMessageNode(message.id);
    if (!node) {
      return;
    }
    var answer = node.querySelector('.cbn-answer');
    var typing = node.querySelector('.cbn-typing');
    if (!answer) {
      return;
    }
    var wasNearBottom = isThreadNearBottom();
    clearNode(answer);
    answer.hidden = !message.text;
    if (message.text) {
      appendFormattedText(answer, message.text);
      answer.classList.add('is-streaming');
    } else {
      answer.classList.remove('is-streaming');
    }
    if (typing) {
      typing.hidden = !!message.text;
    }
    if (wasNearBottom) {
      window.requestAnimationFrame(scrollThreadToBottom);
    }
  }

  function findMessageNode(messageId) {
    var rows = dom.thread.querySelectorAll('.cbn-msg');
    for (var i = 0; i < rows.length; i += 1) {
      if (rows[i].getAttribute('data-message-id') === messageId) {
        return rows[i];
      }
    }
    return null;
  }

  function isThreadNearBottom() {
    if (!dom.thread) {
      return true;
    }
    return dom.thread.scrollHeight - dom.thread.scrollTop - dom.thread.clientHeight <= 96;
  }

  function scrollThreadToBottom() {
    if (!dom.thread) {
      return;
    }
    dom.thread.scrollTop = dom.thread.scrollHeight;
  }

  function scheduleThreadScroll(force) {
    if (state.scrollQueued) {
      return;
    }
    state.scrollQueued = true;
    window.requestAnimationFrame(function () {
      state.scrollQueued = false;
      if (force || isThreadNearBottom()) {
        scrollThreadToBottom();
      }
    });
  }

  /* ---------------------------------------------------------------------- */
  /* Composer and send lifecycle                                             */
  /* ---------------------------------------------------------------------- */

  function handleInput() {
    resizeInput();
    updateComposerUI();
  }

  function handleInputKeydown(event) {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) {
      return;
    }
    event.preventDefault();
    submitComposer();
  }

  function resizeInput() {
    if (!dom.input) {
      return;
    }
    dom.input.style.height = 'auto';
    var nextHeight = Math.min(Math.max(dom.input.scrollHeight, 27), 112);
    dom.input.style.height = nextHeight + 'px';
  }

  function updateComposerUI() {
    if (!dom.input) {
      return;
    }
    var ready = state.configStatus === 'ready';
    var length = dom.input.value.length;
    dom.input.disabled = !ready;
    dom.sendButton.disabled = !ready || state.isStreaming || !dom.input.value.replace(/\s/g, '');
    dom.stopButton.hidden = !state.isStreaming;
    dom.stopButton.disabled = !state.isStreaming;
    dom.counter.textContent = length + ' / ' + MAX_MESSAGE_LENGTH;
    dom.counter.classList.toggle('is-near', length >= 1800 && length < MAX_MESSAGE_LENGTH);
    dom.counter.classList.toggle('is-max', length >= MAX_MESSAGE_LENGTH);
  }

  function updateClearButton() {
    if (!dom.clearButton) {
      return;
    }
    dom.clearButton.hidden = state.messages.length === 0;
  }

  function submitComposer() {
    if (state.configStatus !== 'ready' || state.isStreaming) {
      return;
    }
    var raw = dom.input.value;
    if (!raw || !raw.replace(/\s/g, '')) {
      return;
    }
    var text = normalizeUserMessage(raw);
    if (!text) {
      return;
    }
    dom.input.value = '';
    resizeInput();
    updateComposerUI();
    sendUserText(text, false);
  }

  function sendUserText(rawText, fromInput) {
    if (state.configStatus !== 'ready' || state.isStreaming) {
      return;
    }
    var text = normalizeUserMessage(rawText);
    if (!text) {
      return;
    }
    if (fromInput) {
      dom.input.value = '';
      resizeInput();
      updateComposerUI();
    }
    hideClearConfirm(false);

    var userMessage = {
      id: uid(),
      role: 'user',
      text: text,
      status: 'done',
      sources: []
    };
    state.messages.push(userMessage);
    persistMessages();
    startAssistantReply(text, [userMessage.id]);
  }

  function normalizeUserMessage(value) {
    var text =
      typeof value === 'string'
        ? value.replace(/\r\n?/g, '\n').replace(/^\s+|\s+$/g, '')
        : '';
    if (text.length > MAX_MESSAGE_LENGTH) {
      text = text.slice(0, MAX_MESSAGE_LENGTH);
    }
    return text;
  }

  function startAssistantReply(text, animateIds) {
    if (state.configStatus !== 'ready' || state.isStreaming || !text) {
      return;
    }
    var message = {
      id: uid(),
      role: 'assistant',
      text: '',
      status: 'streaming',
      sources: [],
      errorCode: '',
      errorMessage: '',
      retryText: text
    };
    state.messages.push(message);
    state.isStreaming = true;
    var token = ++state.requestSeq;
    state.active = {
      token: token,
      messageId: message.id,
      controller: null,
      reader: null,
      stoppedByUser: false,
      discard: false
    };
    dom.thread.setAttribute('aria-busy', 'true');
    renderConversation({
      forceBottom: true,
      animateIds: (animateIds || []).concat(message.id)
    });
    updateComposerUI();
    updateClearButton();
    runReply(text, message, token);
  }

  function runReply(text, message, token) {
    performReply(text, message, token).catch(function () {
      if (!isRequestActive(token)) {
        return;
      }
      finalizeError(message, {
        userMessage: '回答生成失败，请稍后重试。'
      });
      finishRequest(token);
    });
  }

  async function performReply(text, message, token) {
    try {
      var controller = createAbortController();
      setActiveController(controller, token);
      try {
        await streamReply(text, message, token, controller);
      } catch (error) {
        if (!isRequestActive(token)) {
          return;
        }
        if (state.active && state.active.stoppedByUser) {
          throw makeStopError();
        }
        if (shouldFallback(error, message)) {
          controller = createAbortController();
          setActiveController(controller, token);
          await restReply(text, message, token, controller);
        } else {
          throw error;
        }
      }
      if (!isRequestActive(token)) {
        return;
      }
      if (state.active && state.active.stoppedByUser) {
        throw makeStopError();
      }
      finalizeSuccess(message);
    } catch (error) {
      if (!isRequestActive(token)) {
        return;
      }
      if (isStopError(error) || (state.active && state.active.stoppedByUser)) {
        finalizeStopped(message);
      } else {
        finalizeError(message, error);
      }
    } finally {
      finishRequest(token);
    }
  }

  function finishRequest(token) {
    if (!state.active || state.active.token !== token) {
      return;
    }
    state.active = null;
    state.isStreaming = false;
    dom.thread.setAttribute('aria-busy', 'false');
    updateComposerUI();
    updateClearButton();
    persistMessages();
    renderConversation({});
    if (state.isOpen && state.configStatus === 'ready') {
      focusSafely(dom.input);
    }
  }

  function finalizeSuccess(message) {
    message.status = 'done';
    message.errorCode = '';
    message.errorMessage = '';
    if (!message.text) {
      message.text = '暂时没有找到合适的回答，请换个问法试试。';
    }
  }

  function finalizeStopped(message) {
    message.status = 'stopped';
    message.errorCode = '';
    message.errorMessage = '';
  }

  function finalizeError(message, error) {
    message.status = 'error';
    message.errorCode = normalizeInlineText(error && error.code, 80);
    message.errorMessage = friendlyErrorMessage(error);
    if (!message.retryText) {
      message.retryText = '';
    }
  }

  function friendlyErrorMessage(error) {
    if (!error) {
      return '回答生成失败，请稍后重试。';
    }
    if (error.userMessage) {
      return normalizeInlineText(error.userMessage, 300);
    }
    if (error.status === 403) {
      return '当前对话无权访问，请刷新页面后重试。';
    }
    if (error.status === 404) {
      return '客服服务暂时不可用，请稍后再试。';
    }
    if (error.status === 429) {
      return '请求过于频繁，请稍后再试。';
    }
    if (error.status >= 500) {
      return '客服服务暂时不可用，请稍后再试。';
    }
    if (error.timedOut) {
      return '连接超时，请检查网络后重试。';
    }
    return '网络连接失败，请检查网络后重试。';
  }

  function retryMessage(messageId) {
    if (state.isStreaming || state.configStatus !== 'ready') {
      return;
    }
    var index = -1;
    for (var i = 0; i < state.messages.length; i += 1) {
      if (state.messages[i].id === messageId) {
        index = i;
        break;
      }
    }
    if (index === -1) {
      return;
    }
    var failed = state.messages[index];
    var retryText = normalizeUserMessage(failed.retryText || findPreviousUserText(index));
    if (!retryText) {
      return;
    }
    state.messages.splice(index, 1);
    persistMessages();
    renderConversation({ forceBottom: true });
    startAssistantReply(retryText, []);
  }

  function findPreviousUserText(index) {
    for (var i = index - 1; i >= 0; i -= 1) {
      if (state.messages[i].role === 'user') {
        return state.messages[i].text;
      }
    }
    return '';
  }

  function stopActiveRequest() {
    if (!state.isStreaming || !state.active) {
      return;
    }
    state.active.stoppedByUser = true;
    if (state.active.reader && typeof state.active.reader.cancel === 'function') {
      try {
        var cancelled = state.active.reader.cancel();
        if (cancelled && typeof cancelled.catch === 'function') {
          cancelled.catch(function () {});
        }
      } catch (error) {
        /* no-op */
      }
    }
    abortController(state.active.controller);
  }

  function setActiveController(controller, token) {
    if (!state.active || state.active.token !== token) {
      return;
    }
    state.active.controller = controller;
    if (state.active.stoppedByUser) {
      abortController(controller);
    }
  }

  function isRequestActive(token) {
    return !!(state.active && state.active.token === token);
  }

  function showClearConfirm() {
    if (state.messages.length === 0 && !state.isStreaming) {
      return;
    }
    state.confirmVisible = true;
    dom.confirmBar.hidden = false;
    focusSafely(dom.cancelClear);
  }

  function hideClearConfirm(returnFocus) {
    if (!state.confirmVisible && dom.confirmBar.hidden) {
      return;
    }
    state.confirmVisible = false;
    dom.confirmBar.hidden = true;
    if (returnFocus) {
      focusSafely(dom.clearButton);
    }
  }

  function clearConversation() {
    if (state.active) {
      var active = state.active;
      state.active = null;
      if (active.reader && typeof active.reader.cancel === 'function') {
        try {
          var cancelled = active.reader.cancel();
          if (cancelled && typeof cancelled.catch === 'function') {
            cancelled.catch(function () {});
          }
        } catch (error) {
          /* no-op */
        }
      }
      abortController(active.controller);
    }
    state.isStreaming = false;
    state.requestSeq += 1;
    state.messages = [];
    state.sessionId = null;
    clearStoredSession();
    storageRemove('sessionStorage', MESSAGES_KEY);
    dom.input.value = '';
    resizeInput();
    hideClearConfirm(false);
    updateComposerUI();
    updateClearButton();
    dom.thread.setAttribute('aria-busy', 'false');
    renderConversation({ forceBottom: true, animateWelcome: true });
    if (state.isOpen) {
      focusSafely(dom.input);
    }
  }

  /* ---------------------------------------------------------------------- */
  /* Streaming transport                                                     */
  /* ---------------------------------------------------------------------- */

  function chatUrl() {
    return (
      API_BASE +
      '/api/v1/public/embed/' +
      encodeURIComponent(PUBLIC_KEY) +
      '/chat/stream'
    );
  }

  function restChatUrl() {
    return API_BASE + '/api/v1/public/embed/' + encodeURIComponent(PUBLIC_KEY) + '/chat';
  }

  function requestBody(text) {
    return JSON.stringify({
      message: text,
      sessionId: state.sessionId || null,
      visitorId: state.visitorId
    });
  }

  async function streamReply(text, message, token, controller) {
    if (typeof window.fetch !== 'function') {
      throw makeFatalError('当前浏览器不支持在线对话，请升级浏览器后重试。', 'UNSUPPORTED_BROWSER');
    }

    var timeoutId = null;
    var timedOut = false;
    if (controller) {
      timeoutId = window.setTimeout(function () {
        timedOut = true;
        abortController(controller);
      }, CONNECT_TIMEOUT_MS);
    }

    var response;
    try {
      response = await window.fetch(chatUrl(), {
        method: 'POST',
        credentials: 'omit',
        cache: 'no-store',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream'
        },
        body: requestBody(text),
        signal: controller ? controller.signal : undefined
      });
    } catch (error) {
      if (timedOut) {
        throw makeTimeoutError();
      }
      if (isAbortError(error) && state.active && state.active.stoppedByUser) {
        throw makeStopError();
      }
      if (typeof error.fallback !== 'boolean') {
        error.fallback = !message.text;
      }
      throw error;
    } finally {
      if (timeoutId) {
        window.clearTimeout(timeoutId);
      }
    }

    if (!isRequestActive(token)) {
      throw makeCancelError();
    }
    if (state.active && state.active.stoppedByUser) {
      throw makeStopError();
    }

    if (!response.ok) {
      var problem = await readProblem(response);
      if (!isRequestActive(token)) {
        throw makeCancelError();
      }
      var allowFallback = response.status === 404 || response.status === 405 || response.status === 501;
      throw makeHttpError(response.status, problem, allowFallback);
    }

    if (!response.body || typeof response.body.getReader !== 'function') {
      throw makeFallbackError('STREAM_UNSUPPORTED');
    }
    if (typeof window.TextDecoder !== 'function') {
      throw makeFallbackError('STREAM_UNSUPPORTED');
    }

    var reader = response.body.getReader();
    if (state.active && state.active.token === token) {
      state.active.reader = reader;
    }
    var decoder = new window.TextDecoder('utf-8');
    var readBuffer = '';
    var eventName = '';
    var dataLines = [];
    var doneReceived = false;
    var deltaSeen = false;
    var streamError = null;
    var parseError = null;
    var completedNormally = false;

    function resetEvent() {
      eventName = '';
      dataLines = [];
    }

    function parseJson(data) {
      try {
        return JSON.parse(data);
      } catch (error) {
        return null;
      }
    }

    function dispatchEvent() {
      if (!dataLines.length && !eventName) {
        resetEvent();
        return;
      }
      var name = eventName || 'message';
      var payload = dataLines.join('\n');
      resetEvent();

      if (name === 'meta') {
        var meta = parseJson(payload);
        if (meta && typeof meta === 'object') {
          if (typeof meta.sessionId === 'string') {
            saveSessionId(meta.sessionId);
          }
          if (typeof meta.messageId === 'string' && meta.messageId.length <= 128) {
            message.messageId = meta.messageId;
          }
        }
        return;
      }

      if (name === 'sources') {
        var sourceData = parseJson(payload);
        if (sourceData && typeof sourceData === 'object') {
          message.sources = normalizeSources(sourceData.sources);
        }
        return;
      }

      if (name === 'delta') {
        var deltaData = parseJson(payload);
        if (!deltaData || typeof deltaData.text !== 'string') {
          parseError = makeFallbackError('STREAM_PARSE_ERROR');
          parseError.fallback = !deltaSeen;
          return;
        }
        deltaSeen = true;
        var nextText = message.text + deltaData.text;
        message.text =
          nextText.length > MAX_ANSWER_LENGTH ? nextText.slice(0, MAX_ANSWER_LENGTH) : nextText;
        updateStreamingMessage(message);
        return;
      }

      if (name === 'done') {
        doneReceived = true;
        return;
      }

      if (name === 'error') {
        var eventError = parseJson(payload);
        var errorObject = new Error('Stream error');
        errorObject.code =
          eventError && typeof eventError.code === 'string'
            ? normalizeInlineText(eventError.code, 80)
            : '';
        errorObject.userMessage =
          eventError && typeof eventError.message === 'string'
            ? normalizeInlineText(eventError.message, 300)
            : '服务暂时不可用，请稍后重试。';
        errorObject.serverEvent = true;
        errorObject.noFallback = true;
        streamError = errorObject;
        return;
      }

      if (name === 'message' && payload === '[DONE]') {
        doneReceived = true;
      }
    }

    function handleLine(rawLine) {
      var line = rawLine;
      if (line.charAt(line.length - 1) === '\r') {
        line = line.slice(0, -1);
      }
      if (line === '') {
        dispatchEvent();
        return;
      }
      if (line.charAt(0) === ':') {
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
    }

    function consumeBuffer(final) {
      readBuffer = readBuffer.replace(/\r\n/g, '\n');
      if (readBuffer.charCodeAt(0) === 0xfeff) {
        readBuffer = readBuffer.slice(1);
      }
      var newlineIndex = readBuffer.indexOf('\n');
      while (newlineIndex !== -1) {
        var line = readBuffer.slice(0, newlineIndex);
        readBuffer = readBuffer.slice(newlineIndex + 1);
        handleLine(line);
        if (doneReceived || streamError || parseError) {
          return;
        }
        newlineIndex = readBuffer.indexOf('\n');
      }
      if (final) {
        if (readBuffer) {
          handleLine(readBuffer);
          readBuffer = '';
        }
        if (!doneReceived && !streamError && !parseError && (dataLines.length || eventName)) {
          dispatchEvent();
        }
      }
    }

    try {
      while (!doneReceived && !streamError && !parseError) {
        var read = await reader.read();
        if (read.done) {
          break;
        }
        if (!isRequestActive(token)) {
          throw makeCancelError();
        }
        if (!read.value) {
          continue;
        }
        readBuffer += decoder.decode(read.value, { stream: true });
        consumeBuffer(false);
      }

      if (!doneReceived && !streamError && !parseError) {
        readBuffer += decoder.decode();
        consumeBuffer(true);
      }
      completedNormally = doneReceived && !streamError && !parseError;
    } catch (error) {
      if (isAbortError(error) || (state.active && state.active.stoppedByUser)) {
        throw makeStopError();
      }
      throw error;
    } finally {
      if (state.active && state.active.reader === reader) {
        state.active.reader = null;
      }
      try {
        var cancelPromise = reader.cancel();
        if (cancelPromise && typeof cancelPromise.catch === 'function') {
          cancelPromise.catch(function () {});
        }
      } catch (ignored) {
        /* no-op */
      }
    }

    if (streamError) {
      throw streamError;
    }
    if (parseError) {
      throw parseError;
    }
    if (state.active && state.active.stoppedByUser) {
      throw makeStopError();
    }
    if (completedNormally) {
      return;
    }
    if (!deltaSeen) {
      throw makeFallbackError('STREAM_EMPTY');
    }
    var interrupted = new Error('Stream interrupted');
    interrupted.fallback = false;
    interrupted.userMessage = '回答传输中断，请重试。';
    throw interrupted;
  }

  async function restReply(text, message, token, controller) {
    var timeoutId = null;
    var timedOut = false;
    if (controller) {
      timeoutId = window.setTimeout(function () {
        timedOut = true;
        abortController(controller);
      }, CONNECT_TIMEOUT_MS);
    }

    try {
      var response = await window.fetch(restChatUrl(), {
        method: 'POST',
        credentials: 'omit',
        cache: 'no-store',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'application/json'
        },
        body: requestBody(text),
        signal: controller ? controller.signal : undefined
      });

      if (!isRequestActive(token)) {
        throw makeCancelError();
      }

      if (!response.ok) {
        var problem = await readProblem(response);
        throw makeHttpError(response.status, problem, false);
      }

      var data;
      try {
        data = await response.json();
      } catch (error) {
        var parseFailure = new Error('Invalid JSON response');
        parseFailure.userMessage = '客服返回了无法解析的内容，请重试。';
        throw parseFailure;
      }

      if (!isRequestActive(token)) {
        throw makeCancelError();
      }
      if (!data || typeof data !== 'object') {
        var emptyFailure = new Error('Empty response');
        emptyFailure.userMessage = '客服返回了空回答，请重试。';
        throw emptyFailure;
      }

      if (typeof data.sessionId === 'string') {
        saveSessionId(data.sessionId);
      }
      if (typeof data.answer === 'string') {
        message.text = cleanText(data.answer, MAX_ANSWER_LENGTH);
      } else {
        message.text = '';
      }
      message.sources = normalizeSources(data.sources);

      if (!message.text) {
        var answerFailure = new Error('Empty answer');
        answerFailure.userMessage = '客服返回了空回答，请重试。';
        throw answerFailure;
      }
    } catch (error) {
      if (timedOut) {
        throw makeTimeoutError();
      }
      if (isAbortError(error) && state.active && state.active.stoppedByUser) {
        throw makeStopError();
      }
      throw error;
    } finally {
      if (timeoutId) {
        window.clearTimeout(timeoutId);
      }
    }
  }

  async function readProblem(response) {
    var info = {
      status: response.status,
      title: '',
      detail: '',
      code: ''
    };
    var text = '';
    try {
      text = await response.text();
    } catch (error) {
      return info;
    }
    if (!text) {
      return info;
    }
    try {
      var parsed = JSON.parse(text);
      if (!parsed || typeof parsed !== 'object') {
        return info;
      }
      info.title = normalizeInlineText(parsed.title, 200);
      info.detail = normalizeInlineText(parsed.detail, 300);
      info.code = normalizeInlineText(parsed.code, 80);
    } catch (error) {
      /* A non-JSON error body is not surfaced to the visitor. */
    }
    return info;
  }

  function makeHttpError(status, info, allowFallback) {
    var error = new Error('HTTP ' + status);
    error.status = status;
    error.code = info && info.code ? info.code : '';
    error.userMessage =
      info && info.detail
        ? info.detail
        : info && info.title
          ? info.title
          : '';
    error.fallback = !!allowFallback;
    error.noFallback = !allowFallback;
    return error;
  }

  function shouldFallback(error, message) {
    if (!error) {
      return !message.text;
    }
    if (isAbortError(error) || error.stopped || error.serverEvent || error.noFallback) {
      return false;
    }
    if (message.text) {
      return false;
    }
    if (error.fallback === true) {
      return true;
    }
    return !error.status;
  }

  function makeFallbackError(code) {
    var error = new Error('Streaming unavailable');
    error.fallback = true;
    error.code = code || '';
    return error;
  }

  function makeTimeoutError() {
    var error = new Error('Timeout');
    error.timedOut = true;
    error.code = 'TIMEOUT';
    error.userMessage = '连接超时，请检查网络后重试。';
    error.fallback = false;
    error.noFallback = true;
    return error;
  }

  function makeFatalError(message, code) {
    var error = new Error(message);
    error.code = code || '';
    error.userMessage = message;
    error.noFallback = true;
    error.fallback = false;
    return error;
  }

  function makeStopError() {
    var error = new Error('Stopped');
    error.stopped = true;
    error.fallback = false;
    return error;
  }

  function makeCancelError() {
    var error = new Error('Cancelled');
    error.cancelled = true;
    error.fallback = false;
    return error;
  }

  function isStopError(error) {
    return !!(error && error.stopped);
  }

  function createAbortController() {
    if (typeof window.AbortController !== 'function') {
      return null;
    }
    try {
      return new window.AbortController();
    } catch (error) {
      return null;
    }
  }

  function abortController(controller) {
    if (!controller || typeof controller.abort !== 'function') {
      return;
    }
    try {
      controller.abort();
    } catch (error) {
      /* no-op */
    }
  }

  function isAbortError(error) {
    return !!(
      error &&
      (error.name === 'AbortError' ||
        error.code === 20 ||
        error.message === 'The user aborted a request.')
    );
  }
})();
