export { Room } from "./room";

const HEX32 = /^[0-9a-f]{32}$/;

export interface Env {
  ROOM: DurableObjectNamespace;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/health") {
      return new Response("ok", { headers: { "content-type": "text/plain" } });
    }

    const m = /^\/v1\/room\/([^/]+)$/.exec(url.pathname);
    if (!m) return new Response("not found", { status: 404 });

    const roomId = m[1];
    const device = url.searchParams.get("device") ?? "";
    if (!HEX32.test(roomId) || !HEX32.test(device)) {
      return new Response("bad room or device id", { status: 400 });
    }
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
      return new Response("expected websocket upgrade", { status: 426 });
    }

    const stub = env.ROOM.get(env.ROOM.idFromName(roomId));
    return stub.fetch(request);
  },
} satisfies ExportedHandler<Env>;
