# ChatBetter embeddable widget

Dependency-free chat widget served by Spring Boot at `/embed/chat.js`. It mounts a fixed host with a Shadow DOM, so host-page CSS cannot leak into the UI.

## Install

```html
<script src="https://your-server/embed/chat.js"
        data-key="pk_live_..."
        data-api="https://your-server"
        defer></script>
```

`data-key` is required; without it the script logs a warning and exits. `data-api` is optional and defaults to the script URL origin.

## Data attributes

| Attribute | Required | Purpose |
| --- | --- | --- |
| `data-key` | yes | Public tenant key used in `/api/v1/public/embed/{key}/...` |
| `data-api` | no | API base URL; default is the `src` origin |

The widget loads lazily on first open. Multiple embeds on one page are ignored after the first instance.

## Theming

Title, welcome copy, suggestions, position and `primaryColor` come from the public config endpoint. Only valid `#rgb`/`#rrggbb` values are applied. The CSS variables live inside the panel's Shadow DOM; the accent and contrast-safe text color are derived automatically.

## Local test

```bash
cd E:\hub\chat-better-ng\client\widget
py -m http.server 5500
```

Open <http://localhost:5500/demo.html>. The landing page renders without a backend; the widget calls `http://localhost:8080` using `pk_demo_local_dev`. Ensure that origin is allowed by the tenant's CORS/`allowedOrigins` setting.

State keys: `cbn_visitor` (localStorage), `cbn_session` (localStorage, scoped per public key), `cbn_messages_<key>` (sessionStorage). Clear conversation resets the session and messages.
