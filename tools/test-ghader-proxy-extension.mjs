import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";
import test from "node:test";

const source = await readFile(
  new URL("../app/src/main/assets/ghader_proxy/background.js", import.meta.url),
  "utf8"
);

function createHarness() {
  let proxyHandler;
  let nativeMessageHandler;
  let disconnectHandler;
  const posted = [];
  const privacyWrites = [];
  const browser = {
    proxy: {
      onRequest: { addListener(fn) { proxyHandler = fn; } },
      onError: { addListener() {} }
    },
    storage: {
      local: {
        async get() { return {}; },
        async set() {}
      }
    },
    privacy: {
      network: {
        networkPredictionEnabled: {
          async get() { return { value: true }; },
          async set(value) { privacyWrites.push(["prediction", value.value]); }
        },
        peerConnectionEnabled: {
          async get() { return { value: true }; },
          async set(value) { privacyWrites.push(["peer", value.value]); }
        }
      }
    },
    runtime: {
      connectNative() {
        return {
          onMessage: { addListener(fn) { nativeMessageHandler = fn; } },
          onDisconnect: { addListener(fn) { disconnectHandler = fn; } },
          postMessage(message) { posted.push(message); },
          disconnect() {}
        };
      }
    }
  };
  vm.runInNewContext(source, { browser, console });
  return {
    proxy: () => proxyHandler(),
    posted,
    privacyWrites,
    async send(message) {
      await nativeMessageHandler(message);
      await new Promise(resolve => setImmediate(resolve));
    },
    disconnect() { disconnectHandler(); }
  };
}

test("extension starts with a loopback blocked-proxy policy", async () => {
  const h = createHarness();
  await new Promise(resolve => setImmediate(resolve));
  assert.deepEqual(JSON.parse(JSON.stringify(h.proxy())), [
    { type: "socks", host: "127.0.0.1", port: 9, proxyDNS: true },
    null
  ]);
  assert.ok(h.privacyWrites.some(([key, value]) => key === "peer" && value === false));
});

test("valid SOCKS5 config returns remote-DNS proxy policy with no listed failover", async () => {
  const h = createHarness();
  await new Promise(resolve => setImmediate(resolve));
  await h.send({
    type: "configure",
    mode: "proxy",
    profile: { host: "192.0.2.10", port: 1080, username: "user", password: "secret" }
  });
  assert.deepEqual(JSON.parse(JSON.stringify(h.proxy())), [
    {
      type: "socks",
      host: "192.0.2.10",
      port: 1080,
      proxyDNS: true,
      username: "user",
      password: "secret"
    },
    null
  ]);
  assert.equal(h.posted.at(-1).accepted, true);
});

test("invalid profile and native disconnect restore the loopback blocked-proxy policy", async () => {
  const h = createHarness();
  await new Promise(resolve => setImmediate(resolve));
  await h.send({
    type: "configure",
    mode: "proxy",
    profile: { host: "192.0.2.10", port: 1080, username: "user", password: "" }
  });
  assert.equal(h.proxy()[0].host, "127.0.0.1");
  h.disconnect();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.proxy()[0].host, "127.0.0.1");
});

test("direct mode is only selected by an explicit native command", async () => {
  const h = createHarness();
  await new Promise(resolve => setImmediate(resolve));
  await h.send({ type: "configure", mode: "direct" });
  assert.deepEqual(JSON.parse(JSON.stringify(h.proxy())), { type: "direct" });
});
