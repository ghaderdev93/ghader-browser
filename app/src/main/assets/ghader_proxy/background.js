/*
 * Ghader built-in proxy controller.
 * No credentials are written to extension storage or logs.
 * Required mode starts blocked and remains blocked if native messaging disconnects.
 */
"use strict";

const NATIVE_APP = "ghader";
const BLACKHOLE = {
  type: "socks",
  host: "127.0.0.1",
  port: 9,
  proxyDNS: true
};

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
  if (mode === "direct") {
    return { type: "direct" };
  }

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
    // The trailing null explicitly prevents fallback to browser/system proxies.
    return [proxy, null];
  }

  // Fail closed when there is no valid profile or the app/native port is gone.
  return [BLACKHOLE, null];
}

browser.proxy.onRequest.addListener(chooseProxy, { urls: ["<all_urls>"] });
browser.proxy.onError.addListener(() => {
  // Do not log request URLs, proxy hosts, or credentials.
});

function applyNativeConfig(message) {
  if (!message || typeof message !== "object") return false;

  if (message.mode === "direct") {
    mode = "direct";
    profile = null;
    return true;
  }

  if (message.mode === "proxy" && validProfile(message.profile)) {
    profile = {
      host: message.profile.host.trim(),
      port: message.profile.port,
      username: message.profile.username || "",
      password: message.profile.password || ""
    };
    mode = "proxy";
    return true;
  }

  // Any malformed or unsupported state stays blocked.
  mode = "required";
  profile = null;
  return false;
}

try {
  nativePort = browser.runtime.connectNative(NATIVE_APP);
  nativePort.onMessage.addListener((message) => {
    if (message && message.type === "configure") {
      const ok = applyNativeConfig(message);
      nativePort.postMessage({ type: "configured", mode: mode, accepted: ok });
    }
  });
  nativePort.onDisconnect.addListener(() => {
    nativePort = null;
    mode = "required";
    profile = null;
  });
  nativePort.postMessage({ type: "ready" });
} catch (_error) {
  mode = "required";
  profile = null;
}
