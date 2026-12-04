/*
 * Ghader built-in proxy controller.
 * The extension routes GeckoView requests only; it never changes device-wide proxy settings.
 * Required mode is fail-closed. Credentials stay in extension memory only.
 */
"use strict";

const NATIVE_APP = "ghader";
const BLOCKED_PROXY = {
  type: "socks",
  host: "127.0.0.1",
  port: 9,
  proxyDNS: true
};

let mode = "required";
let profile = null;
let nativePort = null;
let originalPrivacyDefaults = null;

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
    // The explicit null terminates failover; there is no direct fallback.
    return [proxy, null];
  }

  return [BLOCKED_PROXY, null];
}

browser.proxy.onRequest.addListener(chooseProxy, { urls: ["<all_urls>"] });
browser.proxy.onError.addListener(() => {
  // Do not log URLs, endpoints, or credentials.
});

async function capturePrivacyDefaults() {
  const saved = await browser.storage.local.get("ghaderPrivacyDefaults");
  const stored = saved.ghaderPrivacyDefaults;
  if (stored &&
      typeof stored.networkPredictionEnabled === "boolean" &&
      typeof stored.peerConnectionEnabled === "boolean") {
    originalPrivacyDefaults = stored;
    return;
  }

  const [network, peer] = await Promise.all([
    browser.privacy.network.networkPredictionEnabled.get({}),
    browser.privacy.network.peerConnectionEnabled.get({})
  ]);
  originalPrivacyDefaults = {
    networkPredictionEnabled: network.value,
    peerConnectionEnabled: peer.value
  };
  await browser.storage.local.set({
    ghaderPrivacyDefaults: originalPrivacyDefaults
  });
}

async function enforceProxyPrivacy() {
  await Promise.all([
    browser.privacy.network.networkPredictionEnabled.set({ value: false }),
    browser.privacy.network.peerConnectionEnabled.set({ value: false })
  ]);
}

async function restorePrivacyDefaults() {
  if (!originalPrivacyDefaults) {
    throw new Error("Privacy defaults were not captured");
  }
  await Promise.all([
    browser.privacy.network.networkPredictionEnabled.set({
      value: originalPrivacyDefaults.networkPredictionEnabled
    }),
    browser.privacy.network.peerConnectionEnabled.set({
      value: originalPrivacyDefaults.peerConnectionEnabled
    })
  ]);
}

async function applyNativeConfig(message) {
  if (!message || typeof message !== "object") {
    mode = "required";
    profile = null;
    await enforceProxyPrivacy();
    return false;
  }

  if (message.mode === "direct") {
    mode = "required";
    profile = null;
    await restorePrivacyDefaults();
    mode = "direct";
    return true;
  }

  if (message.mode === "proxy" && validProfile(message.profile)) {
    mode = "required";
    profile = null;
    await enforceProxyPrivacy();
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
  await enforceProxyPrivacy();
  return false;
}

async function startNativeBridge() {
  // The proxy listener already returns the blocked loopback SOCKS endpoint by default.
  await capturePrivacyDefaults();
  await enforceProxyPrivacy();

  nativePort = browser.runtime.connectNative(NATIVE_APP);
  nativePort.onMessage.addListener(async (message) => {
    if (!message || message.type !== "configure") return;
    let accepted = false;
    try {
      accepted = await applyNativeConfig(message);
    } catch (_error) {
      mode = "required";
      profile = null;
      try { await enforceProxyPrivacy(); } catch (_ignored) {}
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
    enforceProxyPrivacy().catch(() => {});
  });
  nativePort.postMessage({ type: "ready" });
}

startNativeBridge().catch(() => {
  mode = "required";
  profile = null;
  // The request listener remains in blocked mode if initialization fails.
});
