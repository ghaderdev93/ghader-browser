/*
 * Ghader built-in proxy controller.
 * Credentials remain in memory only and are never written to extension storage or logs.
 * Required mode starts with a loopback blackhole and never uses proxy failover.
 */
"use strict";

const NATIVE_APP = "ghader";
const BLACKHOLE_PROXY = {
  type: "socks",
  host: "127.0.0.1",
  port: 9,
  proxyDNS: true
};
const BLACKHOLE_SETTINGS = {
  proxyType: "manual",
  socks: "127.0.0.1:9",
  socksVersion: 5,
  proxyDNS: true,
  passthrough: ""
};
const DIRECT_SETTINGS = { proxyType: "none" };

let mode = "required";
let profile = null;
let nativePort = null;

function validProfile(value) {
  if (!value || typeof value !== "object") return false;
  if (typeof value.host !== "string" || !value.host.trim()) return false;
  if (!Number.isInteger(value.port) || value.port < 1 || value.port > 65535) return false;
  const username = typeof value.username === "string" ? value.username : "";
  const password = typeof value.password === "string" ? value.password : "";
  if ((username.length === 0) !== (password.length === 0)) return false;
  if (username.length > 255 || password.length > 255) return false;
  return true;
}

function chooseProxy() {
  if (mode === "direct") return { type: "direct" };

  if (mode === "proxy" && profile) {
    const proxy = {
      type: "socks",
      host: profile.host,
      port: profile.port,
      proxyDNS: true
    };
    if (profile.username) {
      proxy.username = profile.username;
      proxy.password = profile.password;
    }
    // A trailing null prevents fallback to browser/system proxy settings.
    return [proxy, null];
  }

  return [BLACKHOLE_PROXY, null];
}

browser.proxy.onRequest.addListener(chooseProxy, { urls: ["<all_urls>"] });
browser.proxy.onError.addListener(() => {
  // Never log URLs, proxy endpoints, or credentials.
});

async function setBlackhole() {
  await browser.proxy.settings.set({ value: BLACKHOLE_SETTINGS });
}

async function applyNativeConfig(message) {
  if (!message || typeof message !== "object") {
    mode = "required";
    profile = null;
    await setBlackhole();
    return false;
  }

  if (message.mode === "direct") {
    mode = "required";
    profile = null;
    await browser.proxy.settings.set({ value: DIRECT_SETTINGS });
    mode = "direct";
    return true;
  }

  if (message.mode === "proxy" && validProfile(message.profile)) {
    mode = "required";
    profile = null;
    await setBlackhole();
    profile = {
      host: message.profile.host.trim(),
      port: message.profile.port,
      username: message.profile.username || "",
      password: message.profile.password || ""
    };
    mode = "proxy";
    return true;
  }

  mode = "required";
  profile = null;
  await setBlackhole();
  return false;
}

async function startNativeBridge() {
  // Establish a fail-closed browser-wide default before accepting any profile.
  await setBlackhole();
  nativePort = browser.runtime.connectNative(NATIVE_APP);
  nativePort.onMessage.addListener(async (message) => {
    if (!message || message.type !== "configure") return;
    let accepted = false;
    try {
      accepted = await applyNativeConfig(message);
    } catch (_error) {
      mode = "required";
      profile = null;
      try { await setBlackhole(); } catch (_ignored) {}
    }
    nativePort.postMessage({
      type: "configured",
      mode: mode,
      accepted: accepted
    });
  });
  nativePort.onDisconnect.addListener(() => {
    nativePort = null;
    mode = "required";
    profile = null;
    setBlackhole().catch(() => {});
  });
  nativePort.postMessage({ type: "ready" });
}

startNativeBridge().catch(() => {
  mode = "required";
  profile = null;
  // If the browser-level blackhole cannot be installed, do not start the bridge.
});
