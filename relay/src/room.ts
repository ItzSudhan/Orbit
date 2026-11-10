import { DurableObject } from "cloudflare:workers";
import type { Env } from "./index";

export const MAX_MESSAGE_BYTES = 1024 * 1024;
export const MAX_DEVICES = 2;
const RATE_WINDOW_MS = 1000;
const RATE_MAX_MSGS = 500;

interface Attachment {
  /** Device id, or null for sockets rejected with 4009. */
  device: string | null;
  /** Set when superseded by a newer socket of the same device. */
  replaced?: boolean;
}

/** One Durable Object per room. Never inspects payloads (they are E2E encrypted). */
export class Room extends DurableObject<Env> {
  // Best-effort in-memory rate limiter (reset on hibernation, which is fine).
  private rate = new WeakMap<WebSocket, { start: number; n: number }>();

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request: Request): Promise<Response> {
    const device = new URL(request.url).searchParams.get("device")!;
    const pair = new WebSocketPair();
    const [client, server] = [pair[0], pair[1]];

    const others = new Set<string>();
    for (const ws of this.ctx.getWebSockets()) {
      const a = this.att(ws);
      if (a.device && !a.replaced && a.device !== device) others.add(a.device);
    }

    if (others.size >= MAX_DEVICES) {
      this.ctx.acceptWebSocket(server);
      server.serializeAttachment({ device: null } satisfies Attachment);
      server.close(4009, "room full");
      return new Response(null, { status: 101, webSocket: client });
    }

    // Replace any existing socket of the same device.
    for (const ws of this.ctx.getWebSockets(device)) {
      ws.serializeAttachment({ device, replaced: true } satisfies Attachment);
      try {
        ws.close(4000, "replaced");
      } catch {}
    }

    this.ctx.acceptWebSocket(server, [device]);
    server.serializeAttachment({ device } satisfies Attachment);
    this.broadcastPeers();
    return new Response(null, { status: 101, webSocket: client });
  }

  webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): void {
    if (typeof message === "string") return; // only control text is "ping", auto-answered
    if (message.byteLength > MAX_MESSAGE_BYTES) {
      ws.close(1009, "message too big");
      return;
    }
    const now = Date.now();
    let r = this.rate.get(ws);
    if (!r || now - r.start > RATE_WINDOW_MS) {
      r = { start: now, n: 0 };
      this.rate.set(ws, r);
    }
    if (++r.n > RATE_MAX_MSGS) {
      ws.close(1008, "rate limit");
      return;
    }

    const from = this.att(ws);
    if (!from.device || from.replaced) return;
    for (const other of this.ctx.getWebSockets()) {
      const a = this.att(other);
      if (other !== ws && a.device && !a.replaced && a.device !== from.device) {
        try {
          other.send(message);
        } catch {}
      }
    }
  }

  webSocketClose(ws: WebSocket, code: number, reason: string): void {
    this.onGone(ws, code, reason);
  }

  webSocketError(ws: WebSocket): void {
    this.onGone(ws, 1006, "error");
  }

  private onGone(ws: WebSocket, code: number, reason: string): void {
    const a = this.att(ws);
    try {
      ws.close(code === 1005 || code === 1006 ? 1000 : code, reason);
    } catch {}
    if (a.device && !a.replaced) this.broadcastPeers(ws);
  }

  private att(ws: WebSocket): Attachment {
    return (ws.deserializeAttachment() as Attachment | null) ?? { device: null };
  }

  private broadcastPeers(exclude?: WebSocket): void {
    const peers = new Set<string>();
    const targets: WebSocket[] = [];
    for (const ws of this.ctx.getWebSockets()) {
      const a = this.att(ws);
      if (ws === exclude || !a.device || a.replaced || ws.readyState !== WebSocket.OPEN) continue;
      peers.add(a.device);
      targets.push(ws);
    }
    const msg = JSON.stringify({ t: "peers", peers: [...peers].sort() });
    for (const ws of targets) {
      try {
        ws.send(msg);
      } catch {}
    }
  }
}
