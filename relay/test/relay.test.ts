import { exports } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const worker = (exports as unknown as { default: Fetcher }).default;

const rnd = () =>
  [...crypto.getRandomValues(new Uint8Array(16))].map((b) => b.toString(16).padStart(2, "0")).join("");

interface Client {
  ws: WebSocket;
  msgs: (string | ArrayBuffer)[];
  closed: Promise<{ code: number; reason: string }>;
  next(pred?: (m: string | ArrayBuffer) => boolean): Promise<string | ArrayBuffer>;
}

async function connect(room: string, device: string): Promise<Client> {
  const res = await worker.fetch(`https://relay.test/v1/room/${room}?device=${device}`, {
    headers: { Upgrade: "websocket" },
  });
  expect(res.status).toBe(101);
  const ws = res.webSocket as unknown as WebSocket;
  const msgs: (string | ArrayBuffer)[] = [];
  const waiters: (() => void)[] = [];
  ws.addEventListener("message", (e) => {
    msgs.push(e.data as string | ArrayBuffer);
    waiters.splice(0).forEach((w) => w());
  });
  const closed = new Promise<{ code: number; reason: string }>((resolve) =>
    ws.addEventListener("close", (e) => resolve({ code: e.code, reason: e.reason })),
  );
  ws.binaryType = "arraybuffer";
  ws.accept();
  const next = async (pred: (m: string | ArrayBuffer) => boolean = () => true) => {
    const deadline = Date.now() + 5000;
    for (;;) {
      const i = msgs.findIndex(pred);
      if (i >= 0) return msgs.splice(i, 1)[0];
      if (Date.now() > deadline) throw new Error("timeout waiting for message");
      await new Promise<void>((r) => {
        waiters.push(r);
        setTimeout(r, 100);
      });
    }
  };
  return { ws, msgs, closed, next };
}

const peersMsg = (...ids: string[]) => JSON.stringify({ t: "peers", peers: [...ids].sort() });
const isPeers = (want: string) => (m: string | ArrayBuffer) => m === want;
const isBin = (m: string | ArrayBuffer) => typeof m !== "string";
const bytes = (m: string | ArrayBuffer) => new Uint8Array(m as ArrayBuffer);

describe("http", () => {
  it("health", async () => {
    const r = await worker.fetch("https://relay.test/health");
    expect(r.status).toBe(200);
    expect(await r.text()).toBe("ok");
  });

  it("rejects bad ids", async () => {
    const up = { headers: { Upgrade: "websocket" } };
    const f = (p: string) => worker.fetch(`https://relay.test${p}`, up).then((r: Response) => r.status);
    expect(await f(`/v1/room/xyz?device=${rnd()}`)).toBe(400);
    expect(await f(`/v1/room/${rnd()}?device=nothex`)).toBe(400);
    expect(await f(`/v1/room/${rnd()}`)).toBe(400);
    expect(await f(`/v1/room/${rnd().toUpperCase()}?device=${rnd()}`)).toBe(400);
    expect(await f(`/v1/room/${rnd()}0?device=${rnd()}`)).toBe(400);
  });
});

describe("room", () => {
  it("peers messages, forwarding, ping/pong, leave", async () => {
    const room = rnd(), a = rnd(), b = rnd();
    const ca = await connect(room, a);
    await ca.next(isPeers(peersMsg(a)));
    const cb = await connect(room, b);
    await ca.next(isPeers(peersMsg(a, b)));
    await cb.next(isPeers(peersMsg(a, b)));

    ca.ws.send(new Uint8Array([1, 2, 3]));
    expect([...bytes(await cb.next(isBin))]).toEqual([1, 2, 3]);
    cb.ws.send(new Uint8Array([9, 8]));
    expect([...bytes(await ca.next(isBin))]).toEqual([9, 8]);

    // ~900 KiB, both directions, verbatim
    const big = new Uint8Array(900 * 1024).map((_, i) => (i * 31) & 0xff);
    ca.ws.send(big);
    expect(bytes(await cb.next(isBin)).every((v, i) => v === big[i])).toBe(true);
    cb.ws.send(big);
    const got = bytes(await ca.next(isBin));
    expect(got.length).toBe(big.length);
    expect(got.every((v, i) => v === big[i])).toBe(true);

    ca.ws.send("ping");
    expect(await ca.next((m) => m === "pong")).toBe("pong");

    cb.ws.close(1000, "bye");
    await ca.next(isPeers(peersMsg(a)));
    ca.ws.close(1000);
  });

  it("replaces same device and rejects 3rd device with 4009", async () => {
    const room = rnd(), a = rnd(), b = rnd(), c = rnd();
    const a1 = await connect(room, a);
    const cb = await connect(room, b);
    await cb.next(isPeers(peersMsg(a, b)));

    const a2 = await connect(room, a);
    expect((await a1.closed).code).toBe(4000);
    await a2.next(isPeers(peersMsg(a, b)));
    // replacement must not announce a departure of `a`
    expect(cb.msgs.filter((m) => m === peersMsg(b))).toHaveLength(0);

    a2.ws.send(new Uint8Array([7]));
    expect([...bytes(await cb.next((m) => typeof m !== "string"))]).toEqual([7]);

    const cc = await connect(room, c);
    expect((await cc.closed).code).toBe(4009);
    // existing peers unaffected
    cb.ws.send(new Uint8Array([5]));
    expect([...bytes(await a2.next((m) => typeof m !== "string"))]).toEqual([5]);
    expect(a2.msgs.filter((m) => typeof m === "string")).toHaveLength(0);
    a2.ws.close(1000);
    cb.ws.close(1000);
  });

  it("closes sockets sending messages over 1 MiB", async () => {
    const ca = await connect(rnd(), rnd());
    ca.ws.send(new Uint8Array(1024 * 1024 + 1));
    expect((await ca.closed).code).toBe(1009);
  });
});
