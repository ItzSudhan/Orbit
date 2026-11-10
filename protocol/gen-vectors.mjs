// Generates protocol/test-vectors.json using only Node built-in crypto.
// Run: node protocol/gen-vectors.mjs
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const hex = (b) => Buffer.from(b).toString("hex");
const b64 = (b) => Buffer.from(b).toString("base64");

function x25519FromSeed(seedHex) {
  // PKCS8 DER prefix for X25519 private key
  const der = Buffer.concat([Buffer.from("302e020100300506032b656e04220420", "hex"), Buffer.from(seedHex, "hex")]);
  const priv = crypto.createPrivateKey({ key: der, format: "der", type: "pkcs8" });
  const pubDer = crypto.createPublicKey(priv).export({ format: "der", type: "spki" });
  return { priv, privHex: seedHex, pub: pubDer.subarray(pubDer.length - 32) };
}
const pubKeyObj = (raw) =>
  crypto.createPublicKey({ key: Buffer.concat([Buffer.from("302a300506032b656e032100", "hex"), raw]), format: "der", type: "spki" });
const dh = (priv, pubRaw) => crypto.diffieHellman({ privateKey: priv, publicKey: pubKeyObj(pubRaw) });
const sha256 = (...parts) => crypto.createHash("sha256").update(Buffer.concat(parts)).digest();
const hkdf = (ikm, salt, info, len) => Buffer.from(crypto.hkdfSync("sha256", ikm, salt, Buffer.from(info), len));
const deviceId = (pub) => hex(sha256(pub).subarray(0, 16));

const aStatic = x25519FromSeed("a1".repeat(32));
const bStatic = x25519FromSeed("b2".repeat(32));
const aEph = x25519FromSeed("c3".repeat(32));
const bEph = x25519FromSeed("d4".repeat(32));

const ikm = Buffer.concat([dh(aEph.priv, bEph.pub), dh(aStatic.priv, bStatic.pub)]);
const [lo, hi] = Buffer.compare(aEph.pub, bEph.pub) < 0 ? [aEph.pub, bEph.pub] : [bEph.pub, aEph.pub];
const aIsLo = lo.equals(aEph.pub);
const salt = sha256(lo, hi);
const okm = hkdf(ikm, salt, "orbit/v1/session", 64);
const sasN = hkdf(ikm, salt, "orbit/v1/sas", 4).readUInt32BE(0) % 1_000_000;
const roomId = hex(hkdf(dh(aStatic.priv, bStatic.pub), Buffer.alloc(32), "orbit/v1/room", 16));
const pairRoomId = hex(sha256(Buffer.from("orbit/v1/pair"), aStatic.pub).subarray(0, 16));

// Encrypted packet frame sent by A with a fixed nonce
const aSendKey = aIsLo ? okm.subarray(0, 32) : okm.subarray(32, 64);
const nonce = Buffer.from("000102030405060708090a0b", "hex");
const packetJson = '{"id":"00000000-0000-4000-8000-000000000000","type":"ping","body":{"message":"hi"}}';
const plaintext = Buffer.concat([Buffer.from([0x01]), Buffer.from(packetJson, "utf8")]);
const c = crypto.createCipheriv("chacha20-poly1305", aSendKey, nonce, { authTagLength: 16 });
const ct = Buffer.concat([c.update(plaintext), c.final()]);
const frame = Buffer.concat([Buffer.from([0x01]), nonce, ct, c.getAuthTag()]);

const vectors = {
  description: "Orbit protocol v1 test vectors. Device A and B. See PROTOCOL.md §4, §7.",
  a: { staticPriv: aStatic.privHex, staticPub: hex(aStatic.pub), staticPubB64: b64(aStatic.pub), deviceId: deviceId(aStatic.pub),
       ephemeralPriv: aEph.privHex, ephemeralPub: hex(aEph.pub) },
  b: { staticPriv: bStatic.privHex, staticPub: hex(bStatic.pub), staticPubB64: b64(bStatic.pub), deviceId: deviceId(bStatic.pub),
       ephemeralPriv: bEph.privHex, ephemeralPub: hex(bEph.pub) },
  ikm: hex(ikm),
  salt: hex(salt),
  aEphemeralIsLo: aIsLo,
  kLo: hex(okm.subarray(0, 32)),
  kHi: hex(okm.subarray(32, 64)),
  sas: String(sasN).padStart(6, "0"),
  roomId,
  pairRoomIdForA: pairRoomId,
  encryptedFrameFromA: { nonce: hex(nonce), plaintext: hex(plaintext), frame: hex(frame) },
};

const out = path.join(path.dirname(new URL(import.meta.url).pathname), "test-vectors.json");
fs.writeFileSync(out, JSON.stringify(vectors, null, 2) + "\n");
console.log(JSON.stringify(vectors, null, 2));
