# Orbit relay

Cloudflare Worker + Durable Object (SQLite-backed, WebSocket Hibernation API) that forwards
end-to-end encrypted frames between two paired devices. Contract: `../protocol/PROTOCOL.md` section 7.
The relay never inspects payloads.

- `GET /health` returns `ok`
- `GET /v1/room/<roomId>?device=<deviceId>` WebSocket upgrade (both ids `^[0-9a-f]{32}$`, else 400)
- One Durable Object per room, max 2 distinct devices (a 3rd is closed with code 4009)
- A new socket for an existing device id replaces the old one (old closed with 4000)
- Binary messages are forwarded verbatim to the other device
- Text `{"t":"peers","peers":[...]}` is sent to all on every join/leave
- Text `ping` is answered with `pong` by `setWebSocketAutoResponse` (does not wake the DO)
- Limits: message > 1 MiB closes the socket with 1009; more than 500 messages/s closes it with 1008

## Develop and test

```sh
npm install        # .npmrc sets legacy-peer-deps (needed by the vitest plugin)
npm run dev        # wrangler dev on http://localhost:8787
npm test           # vitest + @cloudflare/vitest-plugin (runs in workerd)
npm run typecheck
```

Quick manual check with a local `npm run dev`: `curl localhost:8787/health`.

## Deploy

```sh
npx wrangler login
npm run deploy
```

Wrangler prints the URL `https://orbit-relay.<subdomain>.workers.dev`. Put
`wss://orbit-relay.<subdomain>.workers.dev` into the Mac and Android apps' relay settings.

## Free plan notes

- The Durable Object class uses `new_sqlite_classes`, the only kind allowed on the free plan.
- Workers free: 100,000 requests/day. Each WebSocket connection counts as one request, and incoming
  WebSocket messages are billed at a 20:1 ratio (20 messages = 1 request). `ping` auto-responses are
  not billed and do not wake the DO.
- Durable Objects free: 100,000 requests/day and 13,000 GB-s duration/day. With hibernation the DO
  is not billed while sockets are idle.
- Free-plan Workers have a 10 ms CPU limit per request, and 128 MB memory per DO. Large file transfers
  through the relay consume message quota (1 MiB chunks), so prefer LAN/BLE for bulk data.
- Limits change over time; check the Cloudflare docs for current numbers.
