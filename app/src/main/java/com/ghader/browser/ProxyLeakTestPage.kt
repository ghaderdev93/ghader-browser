package com.ghader.browser

import org.json.JSONObject

/**
 * Browser-side DNS and WebRTC diagnostics.
 *
 * The page is loaded in a short-lived WebView inside Ghader's app process,
 * so its traffic is subject to the same per-app Android VPN routes.
 * DNSLeak.dev observes resolver queries; public STUN providers observe the
 * source address of WebRTC probes. Results are evidence for this run only.
 */
internal object ProxyLeakTestPage {
    fun html(expectedHttpIp: String): String {
        val expected = JSONObject.quote(expectedHttpIp)
        return """
<!doctype html>
<html><head><meta charset="utf-8"></head><body>
<script>
(async function () {
  const expectedHttpIp = $expected;
  const delay = ms => new Promise(resolve => setTimeout(resolve, ms));

  async function dnsTest() {
    try {
      const start = await fetch('/api/new', {
        headers: { 'Accept': 'application/json' },
        cache: 'no-store'
      });
      if (!start.ok) throw new Error('DNS test start HTTP ' + start.status);
      const created = await start.json();
      if (!created.testId || !Array.isArray(created.hostnames) || !created.hostnames.length) {
        throw new Error('DNS test returned no probe hostnames');
      }

      // Each unique hostname causes a fresh DNS lookup. The TLS/HTTP request
      // itself is expected to fail; the resolver observation is the evidence.
      const lookups = created.hostnames.map(host => {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 4500);
        return fetch('https://' + host + '/', {
          mode: 'no-cors',
          cache: 'no-store',
          signal: controller.signal
        }).catch(() => null).finally(() => clearTimeout(timer));
      });
      await Promise.race([Promise.all(lookups), delay(5500)]);

      let result = null;
      for (let attempt = 0; attempt < 3; attempt++) {
        await delay(900);
        const response = await fetch('/api/result/' + encodeURIComponent(created.testId), {
          headers: { 'Accept': 'application/json' },
          cache: 'no-store'
        });
        if (!response.ok) throw new Error('DNS test result HTTP ' + response.status);
        result = await response.json();
        if (Number(result.lookups || 0) >= created.hostnames.length) break;
      }
      const groups = Array.isArray(result.groups) ? result.groups : [];
      const observedLookups = Number(result.lookups || 0);
      const complete = observedLookups >= created.hostnames.length;
      return {
        status: complete && result.verdict && result.verdict.status ? result.verdict.status : 'inconclusive',
        detail: (result.verdict && result.verdict.detail ? result.verdict.detail : '') +
          (complete ? '' : ' — لم تصل كل استعلامات الاختبار إلى خادم الرصد، لذلك النتيجة غير حاسمة.'),
        lookups: observedLookups,
        expectedLookups: created.hostnames.length,
        resolvers: groups.map(group => ({
          label: group.label || group.operator || 'Resolver غير معروف',
          country: group.country || '',
          city: group.city || '',
          status: group.status || '',
          members: Array.isArray(group.members) ? group.members.length : 0
        }))
      };
    } catch (error) {
      return { status: 'unavailable', detail: String(error && error.message || error), lookups: 0, expectedLookups: 0, resolvers: [] };
    }
  }

  function isPrivateAddress(address) {
    if (address.indexOf(':') >= 0) {
      const value = address.toLowerCase();
      return value === '::1' || value === '::' || value.startsWith('fc') ||
        value.startsWith('fd') || value.startsWith('fe80:') ||
        value.startsWith('ff') || value.startsWith('2001:db8:');
    }
    const parts = address.split('.').map(Number);
    if (parts.length !== 4 || parts.some(n => !Number.isInteger(n) || n < 0 || n > 255)) return false;
    const a = parts[0], b = parts[1], c = parts[2];
    return a === 0 || a === 10 || a === 127 || a >= 224 ||
      (a === 100 && b >= 64 && b <= 127) ||
      (a === 169 && b === 254) ||
      (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) ||
      (a === 192 && b === 0 && c === 2) ||
      (a === 198 && (b === 18 || b === 19 || b === 51)) ||
      (a === 203 && b === 0 && c === 113);
  }

  function looksLikeIp(address) {
    if (address.indexOf(':') >= 0) return /^[0-9a-f:]+$/i.test(address);
    return /^\d{1,3}(\.\d{1,3}){3}$/.test(address);
  }

  async function webrtcTest() {
    if (typeof RTCPeerConnection !== 'function') {
      return { status: 'unavailable', detail: 'RTCPeerConnection غير متاح في WebView؛ لم يُنفّذ الاختبار.', candidates: [] };
    }
    let pc;
    try {
      pc = new RTCPeerConnection({
        iceServers: [
          { urls: 'stun:stun.cloudflare.com:3478' },
          { urls: 'stun:stun.l.google.com:19302' }
        ]
      });
      const found = [];
      const seen = new Set();
      let resolveGathering;
      const gatheringDone = new Promise(resolve => { resolveGathering = resolve; });
      pc.onicecandidate = event => {
        if (!event.candidate) {
          resolveGathering();
          return;
        }
        const raw = event.candidate.candidate || '';
        const typeMatch = raw.match(/\styp\s+(host|srflx|prflx|relay)(?:\s|$)/);
        const tokens = raw.trim().split(/\s+/);
        const address = tokens.length > 4 ? tokens[4] : '';
        const type = typeMatch ? typeMatch[1] : 'unknown';
        const key = type + '|' + address;
        if (address && !seen.has(key)) {
          seen.add(key);
          found.push({ type, address, protocol: tokens[2] || '' });
        }
      };
      pc.onicegatheringstatechange = () => {
        if (pc.iceGatheringState === 'complete') resolveGathering();
      };
      pc.createDataChannel('ghader-network-check');
      const offer = await pc.createOffer();
      await pc.setLocalDescription(offer);
      await Promise.race([gatheringDone, delay(9000)]);

      const expectedIsIp = looksLikeIp(expectedHttpIp);
      const expectedFamily = expectedHttpIp.indexOf(':') >= 0 ? 6 : 4;
      const publicCandidates = found.filter(item =>
        looksLikeIp(item.address) && !isPrivateAddress(item.address));
      const mismatches = publicCandidates.filter(item => {
        const family = item.address.indexOf(':') >= 0 ? 6 : 4;
        return expectedIsIp && family === expectedFamily &&
          item.address.toLowerCase() !== expectedHttpIp.toLowerCase();
      });
      const otherFamily = publicCandidates.filter(item =>
        expectedIsIp && (item.address.indexOf(':') >= 0 ? 6 : 4) !== expectedFamily);
      const localRaw = found.filter(item =>
        item.type === 'host' && looksLikeIp(item.address) && isPrivateAddress(item.address));
      const publicHost = found.filter(item =>
        item.type === 'host' && looksLikeIp(item.address) && !isPrivateAddress(item.address));

      let status = 'inconclusive';
      let detail = '';
      if (mismatches.length || publicHost.some(item =>
          !expectedIsIp || item.address.toLowerCase() !== expectedHttpIp.toLowerCase())) {
        status = 'leak';
        detail = 'ظهر عنوان عام عبر WebRTC مختلف عن عنوان HTTPS الذي رآه خادم الفحص.';
      } else if (otherFamily.length) {
        status = 'possible';
        detail = 'ظهر عنوان عام من عائلة IP مختلفة؛ لا يمكن مقارنته بعنوان HTTPS الحالي بشكل حاسم.';
      } else if (localRaw.length) {
        status = 'local_exposure';
        detail = 'ظهرت عناوين IP محلية مباشرة ضمن host candidates بدلاً من إخفائها بأسماء mDNS.';
      } else if (publicCandidates.length && expectedIsIp) {
        status = 'no_leak';
        detail = 'العناوين العامة التي أعادها STUN تطابق عنوان HTTPS ضمن العائلة نفسها.';
      } else if (!found.length) {
        detail = 'لم تظهر ICE candidates؛ قد يكون WebRTC معطلاً أو أن STUN/UDP محجوب. النتيجة غير حاسمة.';
      } else {
        detail = 'لم يظهر عنوان عام قابل للمقارنة؛ لا يمكن إعلان نجاح الاختبار.';
      }

      return {
        status, detail,
        candidates: found.slice(0, 20),
        stunServers: ['stun.cloudflare.com:3478', 'stun.l.google.com:19302']
      };
    } catch (error) {
      return { status: 'unavailable', detail: String(error && error.message || error), candidates: [] };
    } finally {
      if (pc) pc.close();
    }
  }

  const [dns, webrtc] = await Promise.all([dnsTest(), webrtcTest()]);
  window.__ghaderLeakReport = JSON.stringify({ dns, webrtc });
})();
</script></body></html>
        """.trimIndent()
    }
}
