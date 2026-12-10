package com.example.browser

import java.util.Locale

object AdvancedAntiDetectShield {

    fun resolveLocaleForIpGeo(
        @Suppress("UNUSED_PARAMETER") ipGeo: PrivacyFingerprintShield.IpGeoOverride?
    ): String = "en-US"

    fun resolveLanguagesJsArray(targetLocale: String, isAppleSafari: Boolean): String {
        return if (isAppleSafari) {
            "['$targetLocale']"
        } else {
            val baseLang = targetLocale.substringBefore('-').ifBlank { "en" }
            if (targetLocale.equals(baseLang, ignoreCase = true)) {
                "['$targetLocale']"
            } else {
                "['$targetLocale', '$baseLang']"
            }
        }
    }

    fun buildAcceptLanguageHeader(ipGeo: PrivacyFingerprintShield.IpGeoOverride?): String {
        val primary = resolveLocaleForIpGeo(ipGeo)
        val base = primary.substringBefore('-').ifBlank { "en" }
        return if (primary.equals(base, ignoreCase = true)) {
            primary
        } else {
            "$primary,$base;q=0.9"
        }
    }

    private fun jsEscape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("'", "\\'")
        .replace("\n", "")
        .replace("\r", "")

    private fun buildWebGpuLimitsJs(spec: PrivacyFingerprintShield.ParsedUaSpec): String {
        val maxTex2D = spec.fidelity.webGlProfile.maxTextureSize.coerceIn(8192, 16384)
        val tier = spec.cpuPerformanceTier
        val maxBufferSize = when {
            !spec.isMobile && tier >= 4 -> 2147483648L
            tier >= 4 -> 1073741824L
            tier == 3 -> 536870912L
            else -> 268435456L
        }
        val maxStorageBinding = when {
            tier >= 4 -> 268435456L
            tier == 3 -> 134217728L
            else -> 134217728L
        }
        val maxComputeInvocations = when {
            tier >= 4 -> 1024
            tier == 3 -> 512
            else -> 256
        }
        val maxWorkgroupStorage = if (tier >= 3) 32768 else 16384
        val maxColorAttach = spec.fidelity.webGlProfile.maxColorAttachments.coerceIn(4, 8)
        val maxUniformBinding = if (tier >= 3) 65536 else 16384
        val maxBindGroups = if (tier >= 3) 4 else 4
        val maxSamplers = if (tier >= 3) 16 else 16
        return """{
            maxTextureDimension1D: $maxTex2D,
            maxTextureDimension2D: $maxTex2D,
            maxTextureDimension3D: 2048,
            maxTextureArrayLayers: ${spec.fidelity.webGlProfile.maxArrayTextureLayers},
            maxBindGroups: $maxBindGroups,
            maxBindGroupsPlusVertexBuffers: 24,
            maxBindingsPerBindGroup: 1000,
            maxDynamicUniformBuffersPerPipelineLayout: 8,
            maxDynamicStorageBuffersPerPipelineLayout: 4,
            maxSampledTexturesPerShaderStage: $maxSamplers,
            maxSamplersPerShaderStage: $maxSamplers,
            maxStorageBuffersPerShaderStage: 8,
            maxStorageTexturesPerShaderStage: 4,
            maxUniformBuffersPerShaderStage: 12,
            maxUniformBufferBindingSize: $maxUniformBinding,
            maxStorageBufferBindingSize: $maxStorageBinding,
            minUniformBufferOffsetAlignment: 256,
            minStorageBufferOffsetAlignment: 256,
            maxVertexBuffers: 8,
            maxBufferSize: $maxBufferSize,
            maxVertexAttributes: ${spec.fidelity.webGlProfile.maxVertexAttribs},
            maxVertexBufferArrayStride: 2048,
            maxInterStageShaderComponents: 60,
            maxInterStageShaderVariables: 16,
            maxColorAttachments: $maxColorAttach,
            maxColorAttachmentBytesPerSample: 32,
            maxComputeWorkgroupStorageSize: $maxWorkgroupStorage,
            maxComputeInvocationsPerWorkgroup: $maxComputeInvocations,
            maxComputeWorkgroupSizeX: $maxComputeInvocations,
            maxComputeWorkgroupSizeY: $maxComputeInvocations,
            maxComputeWorkgroupSizeZ: 64,
            maxComputeWorkgroupsPerDimension: 65535
        }""".trimIndent().replace("\n", " ")
    }

    fun buildWorkerPreambleScript(
        spec: PrivacyFingerprintShield.ParsedUaSpec,
        identitySeed: Long,
        timezoneId: String,
        tzOffsetMin: Int,
        targetLocale: String
    ): String {
        val uaEsc = jsEscape(spec.ua)
        val appVerEsc = jsEscape(spec.ua.removePrefix("Mozilla/"))
        val platEsc = jsEscape(spec.jsPlatform)
        val vendorEsc = jsEscape(spec.jsVendor)
        val chPlatformEsc = jsEscape(spec.platform)
        val chPlatVerEsc = jsEscape(spec.platformVersion)
        val chModelEsc = jsEscape(spec.model)
        val chArchEsc = jsEscape(spec.architecture)
        val chFullVerEsc = jsEscape(spec.chromeFullVersion)
        val chMajorEsc = jsEscape(spec.chromeMajorVersion)
        val brandNameEsc = jsEscape(spec.browserBrandName)
        val brandMajorEsc = jsEscape(spec.browserMajorVersion)
        val brandFullVerEsc = jsEscape(spec.browserFullVersion)
        val gpuVendorEsc = jsEscape(spec.gpuVendor)
        val gpuRendererEsc = jsEscape(spec.gpuRenderer)
        val tzIdEsc = jsEscape(timezoneId.ifBlank { "Asia/Dhaka" })
        val localeEsc = jsEscape(targetLocale)
        val isAppleSafari = spec.platform == "iOS" || (spec.platform == "macOS" && spec.jsVendor.contains("Apple"))
        val isFirefox = spec.isFirefox
        val chromeMajorInt = spec.chromeMajorVersion.toIntOrNull() ?: 134
        val hideWorkerCpuPerf = isAppleSafari || isFirefox || chromeMajorInt < 130
        val langsJs = resolveLanguagesJsArray(localeEsc, isAppleSafari)
        val downlinkStr = String.format(Locale.US, "%.1f", spec.netDownlinkMbps)
        val gl = spec.fidelity.webGlProfile
        val pointSizeStr = String.format(Locale.US, "%.3f", gl.maxPointSize)
        val blockedExtsJs = gl.blockedExtensions.joinToString(prefix = "[", postfix = "]", separator = ",") {
            "'" + it.replace("\\", "\\\\").replace("'", "\\'") + "'"
        }
        val wWebglVersionStr = if (isAppleSafari) "WebGL 1.0 (OpenGL ES 2.0 Metal - 88.1)" else "WebGL 1.0 (OpenGL ES 2.0 Chromium)"
        val wWebglGlslStr = if (isAppleSafari) "WebGL GLSL ES 1.00 (OpenGL ES GLSL ES 1.00 Metal - 88.1)" else "WebGL GLSL ES 1.00 (OpenGL ES GLSL ES 1.00 Chromium)"
        val wWebgl2VersionStr = if (isAppleSafari) "WebGL 2.0 (OpenGL ES 3.0 Metal - 88.1)" else "WebGL 2.0 (OpenGL ES 3.0 Chromium)"
        val wWebgl2GlslStr = if (isAppleSafari) "WebGL GLSL ES 3.00 (OpenGL ES GLSL ES 3.00 Metal - 88.1)" else "WebGL GLSL ES 3.00 (OpenGL ES GLSL ES 3.00 Chromium)"
        val wAndroidMajor = spec.platformVersion.substringBefore('.').toIntOrNull() ?: 15
        val wWebGpuSupported = !isAppleSafari && !isFirefox && (spec.platform != "Android" || wAndroidMajor >= 12)
        val wGpuShortEsc = jsEscape(spec.gpuShortName)
        val wGpuLimitsJs = buildWebGpuLimitsJs(spec)

        return """
            (function(workerSelf) {
              try {
                if (!workerSelf || workerSelf.__blastWorkerShielded) return;
                try {
                  Object.defineProperty(workerSelf, '__blastWorkerShielded', { value: true, enumerable: false, configurable: true });
                } catch (_) {}

                const wResolveRelative = function(u) {
                  try {
                    const base = workerSelf.__blastWorkerBaseUrl;
                    if (!base || typeof u !== 'string') return u;
                    const s = u.trim();
                    if (!s || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(s) || s.indexOf('//') === 0) return u;
                    return new workerSelf.URL(s, base).href;
                  } catch (_) {
                    return u;
                  }
                };
                if (typeof workerSelf.importScripts === 'function') {
                  const origImportScripts = workerSelf.importScripts;
                  workerSelf.importScripts = function() {
                    const resolved = Array.prototype.map.call(arguments, wResolveRelative);
                    return origImportScripts.apply(this, resolved);
                  };
                }
                const wNativeMap = new WeakMap();
                const wMarkNative = function(fn, fnName, expectedLen) {
                  if (typeof fn === 'function') {
                    wNativeMap.set(fn, 'function ' + (fnName || '') + '() { [native code] }');
                    if (fnName) {
                      try { Object.defineProperty(fn, 'name', { value: fnName, configurable: true }); } catch (_) {}
                    }
                    if (typeof expectedLen === 'number') {
                      try { Object.defineProperty(fn, 'length', { value: expectedLen, configurable: true }); } catch (_) {}
                    }
                  }
                  return fn;
                };
                const wAttachProtoAndTag = function(obj, nativeProto, tagName) {
                  if (!obj || typeof obj !== 'object') return obj;
                  try {
                    if (nativeProto && Object.getPrototypeOf(obj) !== nativeProto) {
                      Object.setPrototypeOf(obj, nativeProto);
                    }
                  } catch (_) {}
                  if (tagName && typeof Symbol !== 'undefined' && Symbol.toStringTag) {
                    try {
                      Object.defineProperty(obj, Symbol.toStringTag, { value: tagName, configurable: true });
                    } catch (_) {}
                  }
                  return obj;
                };
                const wBaseHrefStr = String(workerSelf.__blastWorkerBaseUrl || (workerSelf.location && workerSelf.location.href) || '');
                const wIsLocalOrPrivateHost = function(h) {
                  if (!h) return false;
                  const s = String(h).trim().toLowerCase().replace(/^\[|\]$/g, '');
                  if (!s) return false;
                  if (s === 'localhost' || s.endsWith('.localhost') || s === '0.0.0.0' || s === '::1' || s === '::') return true;
                  if (s.startsWith('127.') || s.startsWith('169.254.') || s.startsWith('fe80:')) return true;
                  if (s.startsWith('10.') || s.startsWith('192.168.') || s.startsWith('fc') || s.startsWith('fd')) return true;
                  const m172 = /^172\.(\d+)\./.exec(s);
                  if (m172) {
                    const second = parseInt(m172[1], 10);
                    if (second >= 16 && second <= 31) return true;
                  }
                  return false;
                };
                const wPageHost = (function() {
                  try { return new workerSelf.URL(wBaseHrefStr).hostname || ''; } catch (_) { return ''; }
                })();
                const wIsBlockedLocalUrl = function(rawUrl) {
                  if (!rawUrl || wIsLocalOrPrivateHost(wPageHost)) return false;
                  try {
                    const resolved = wResolveRelative(typeof rawUrl === 'object' && rawUrl && 'url' in rawUrl ? rawUrl.url : String(rawUrl));
                    const u = new workerSelf.URL(resolved, wBaseHrefStr || 'https://localhost.invalid/');
                    return wIsLocalOrPrivateHost(u.hostname);
                  } catch (_) { return false; }
                };
                if (typeof workerSelf.fetch === 'function') {
                  const origWFetch = workerSelf.fetch.bind(workerSelf);
                  workerSelf.fetch = wMarkNative(function(input, init) {
                    const rawTarget = (typeof input === 'string') ? wResolveRelative(input) : input;
                    if (wIsBlockedLocalUrl(rawTarget)) {
                      const P = workerSelf.Promise || Promise;
                      return P.reject(new TypeError('Failed to fetch'));
                    }
                    return origWFetch(rawTarget, init);
                  }, 'fetch', 1);
                }
                if (workerSelf.XMLHttpRequest && workerSelf.XMLHttpRequest.prototype && workerSelf.XMLHttpRequest.prototype.open) {
                  const origWXhrOpen = workerSelf.XMLHttpRequest.prototype.open;
                  workerSelf.XMLHttpRequest.prototype.open = wMarkNative(function(method, url) {
                    const resolved = wResolveRelative(url);
                    if (wIsBlockedLocalUrl(resolved)) {
                      throw new workerSelf.DOMException('Network access to local host blocked', 'SecurityError');
                    }
                    const args = Array.prototype.slice.call(arguments);
                    args[1] = resolved;
                    return origWXhrOpen.apply(this, args);
                  }, 'open', 2);
                }
                if (typeof workerSelf.WebSocket === 'function') {
                  const OrigWWS = workerSelf.WebSocket;
                  const WrappedWWS = wMarkNative(function(url, protocols) {
                    if (wIsBlockedLocalUrl(url)) {
                      throw new workerSelf.DOMException('WebSocket local host blocked', 'SecurityError');
                    }
                    return arguments.length > 1 ? new OrigWWS(url, protocols) : new OrigWWS(url);
                  }, 'WebSocket', 1);
                  WrappedWWS.prototype = OrigWWS.prototype;
                  try { Object.defineProperty(workerSelf, 'WebSocket', { value: WrappedWWS, writable: true, configurable: true }); } catch (_) {}
                }
                if (typeof workerSelf.EventSource === 'function') {
                  const OrigWES = workerSelf.EventSource;
                  const WrappedWES = wMarkNative(function(url, opts) {
                    if (wIsBlockedLocalUrl(url)) {
                      throw new workerSelf.DOMException('EventSource local host blocked', 'SecurityError');
                    }
                    return arguments.length > 1 ? new OrigWES(url, opts) : new OrigWES(url);
                  }, 'EventSource', 1);
                  WrappedWES.prototype = OrigWES.prototype;
                  try { Object.defineProperty(workerSelf, 'EventSource', { value: WrappedWES, writable: true, configurable: true }); } catch (_) {}
                }
                if (workerSelf.Function && workerSelf.Function.prototype && workerSelf.Function.prototype.toString) {
                  const origWToStr = workerSelf.Function.prototype.toString;
                  const wrappedWToStr = wMarkNative(function() {
                    if (typeof this === 'function' && wNativeMap.has(this)) {
                      return wNativeMap.get(this);
                    }
                    return origWToStr.apply(this, arguments);
                  }, 'toString');
                  try {
                    Object.defineProperty(workerSelf.Function.prototype, 'toString', {
                      value: wrappedWToStr,
                      writable: true,
                      configurable: true
                    });
                  } catch (_) {}
                }

                const wDef = function(obj, prop, getter) {
                  try {
                    if (!obj) return;
                    const d = Object.getOwnPropertyDescriptor(obj, prop);
                    const isEnum = d ? !!d.enumerable : true;
                    Object.defineProperty(obj, prop, {
                      get: wMarkNative(getter, 'get ' + prop),
                      enumerable: isEnum,
                      configurable: true
                    });
                  } catch (_) {}
                };

                const wNavProto = workerSelf.WorkerNavigator
                  ? workerSelf.WorkerNavigator.prototype
                  : (workerSelf.navigator ? Object.getPrototypeOf(workerSelf.navigator) : null);
                if (wNavProto) {
                  wDef(wNavProto, 'userAgent', () => '$uaEsc');
                  wDef(wNavProto, 'appVersion', () => '$appVerEsc');
                  wDef(wNavProto, 'platform', () => '$platEsc');
                  wDef(wNavProto, 'vendor', () => '$vendorEsc');
                  wDef(wNavProto, 'hardwareConcurrency', () => ${spec.hardwareConcurrency});
                  wDef(wNavProto, 'languages', () => Object.freeze($langsJs));
                  wDef(wNavProto, 'language', () => '$localeEsc');
                  wDef(wNavProto, 'webdriver', () => false);

                  if ($isAppleSafari || $isFirefox) {
                    wDef(wNavProto, 'deviceMemory', () => undefined);
                    wDef(wNavProto, 'userAgentData', () => undefined);
                    wDef(wNavProto, 'connection', () => undefined);
                    wDef(wNavProto, 'cpuPerformance', () => undefined);
                    wDef(wNavProto, 'ml', () => undefined);
                  } else {
                    wDef(wNavProto, 'deviceMemory', () => ${spec.jsDeviceMemory});
                    if ($hideWorkerCpuPerf) {
                      wDef(wNavProto, 'cpuPerformance', () => undefined);
                    } else if ('cpuPerformance' in wNavProto) {
                      wDef(wNavProto, 'cpuPerformance', () => ${spec.cpuPerformanceTier});
                    }
                    const wConnObj = {
                      ${if (spec.isMobile) "type: '${if (spec.canvasPixelSeed % 3 == 0) "wifi" else "cellular"}'," else ""}
                      effectiveType: '4g',
                      rtt: ${spec.netRttMs},
                      downlink: $downlinkStr,
                      downlinkMax: 100,
                      saveData: false,
                      onchange: null${if (spec.isMobile) ",\n                      ontypechange: null" else ""}
                    };
                    wAttachProtoAndTag(wConnObj, workerSelf.NetworkInformation ? workerSelf.NetworkInformation.prototype : null, 'NetworkInformation');
                    wDef(wNavProto, 'connection', () => wConnObj);
                    const wBrands = [
                      { brand: 'Chromium', version: '$chMajorEsc' },
                      { brand: '$brandNameEsc', version: '$brandMajorEsc' },
                      { brand: 'Not-A.Brand', version: '99' }
                    ];
                    const wFullBrands = [
                      { brand: 'Chromium', version: '$chFullVerEsc' },
                      { brand: '$brandNameEsc', version: '$brandFullVerEsc' },
                      { brand: 'Not-A.Brand', version: '99.0.0.0' }
                    ];
                    const wHighMap = {
                      architecture: '$chArchEsc',
                      bitness: '${spec.bitness}',
                      formFactors: [${if (spec.isMobile) "'Mobile'" else "'Desktop'"}],
                      model: '$chModelEsc',
                      platformVersion: '$chPlatVerEsc',
                      uaFullVersion: '$chFullVerEsc',
                      fullVersionList: wFullBrands,
                      wow64: false
                    };
                    const wUaData = {
                      brands: wBrands,
                      mobile: ${spec.isMobile},
                      platform: '$chPlatformEsc',
                      getHighEntropyValues: wMarkNative(function(hints) {
                        const P = workerSelf.Promise || Promise;
                        const out = { brands: wBrands, mobile: ${spec.isMobile}, platform: '$chPlatformEsc' };
                        if (Array.isArray(hints)) {
                          hints.forEach(function(h) {
                            if (h && Object.prototype.hasOwnProperty.call(wHighMap, h)) {
                              out[h] = wHighMap[h];
                            }
                          });
                        }
                        return P.resolve(out);
                      }, 'getHighEntropyValues', 1),
                      toJSON: wMarkNative(function() {
                        return { brands: wBrands, mobile: ${spec.isMobile}, platform: '$chPlatformEsc' };
                      }, 'toJSON', 0)
                    };
                    wAttachProtoAndTag(wUaData, workerSelf.NavigatorUAData ? workerSelf.NavigatorUAData.prototype : null, 'NavigatorUAData');
                    wDef(wNavProto, 'userAgentData', () => wUaData);
                  }
                }

                // Worker Storage quota / persisted isolation matching Window
                if (workerSelf.navigator && workerSelf.navigator.storage) {
                  try {
                    const WP = workerSelf.Promise || Promise;
                    const wRomBytes = ${spec.romGb} * 1073741824;
                    const wQuotaBytes = Math.round(wRomBytes * 0.72);
                    const wUsagePct = 0.018 + ((${spec.canvasPixelSeed} % 79) / 1000.0);
                    const wUsageBytes = Math.round(wRomBytes * wUsagePct);
                    const wIdbRatio = 0.25 + ((${spec.canvasDeltaR} % 30) / 100.0);
                    const wEstimateFn = wMarkNative(function() {
                      return WP.resolve({
                        quota: wQuotaBytes,
                        usage: wUsageBytes,
                        usageDetails: {
                          indexedDB: Math.round(wUsageBytes * wIdbRatio),
                          caches: Math.round(wUsageBytes * (1.0 - wIdbRatio))
                        }
                      });
                    }, 'estimate');
                    const wFalsePromiseFn = function(nm) {
                      return wMarkNative(function() { return WP.resolve(false); }, nm);
                    };
                    const wStorageProto = (typeof workerSelf.StorageManager !== 'undefined' && workerSelf.StorageManager.prototype)
                      ? workerSelf.StorageManager.prototype
                      : Object.getPrototypeOf(workerSelf.navigator.storage);
                    [wStorageProto, workerSelf.navigator.storage].forEach(function(stObj) {
                      if (!stObj) return;
                      try {
                        if ('estimate' in stObj) stObj.estimate = wEstimateFn;
                        if ('persisted' in stObj) stObj.persisted = wFalsePromiseFn('persisted');
                        if ('persist' in stObj) stObj.persist = wFalsePromiseFn('persist');
                      } catch (_) {}
                    });
                  } catch (_) {}
                }

                // Worker Intl locale & timezone synchronization (including empty [] array guard)
                const wNeedsLoc = function(loc) {
                  return loc === undefined || loc === null || (Array.isArray(loc) && loc.length === 0);
                };
                let wOrigDTF = null;
                if (workerSelf.Intl) {
                  const WIntl = workerSelf.Intl;
                  if (WIntl.DateTimeFormat) {
                    const OrigWDTF = WIntl.DateTimeFormat;
                    wOrigDTF = OrigWDTF;
                    const WrappedWDTF = function(locales, options) {
                      const useLoc = wNeedsLoc(locales) ? '$localeEsc' : locales;
                      const hasTz = options && typeof options === 'object' && options.timeZone;
                      const merged = hasTz ? options : Object.assign({}, options || {}, { timeZone: '$tzIdEsc' });
                      try { return new OrigWDTF(useLoc, merged); } catch (_) { return new OrigWDTF(locales, options); }
                    };
                    WrappedWDTF.prototype = OrigWDTF.prototype;
                    if (typeof OrigWDTF.supportedLocalesOf === 'function') {
                      WrappedWDTF.supportedLocalesOf = wMarkNative(OrigWDTF.supportedLocalesOf.bind(OrigWDTF), 'supportedLocalesOf', 1);
                    }
                    wMarkNative(WrappedWDTF, 'DateTimeFormat', 0);
                    try { Object.defineProperty(WIntl, 'DateTimeFormat', { value: WrappedWDTF, writable: true, configurable: true }); } catch (_) {}
                  }
                  ['NumberFormat', 'Collator', 'RelativeTimeFormat', 'PluralRules', 'ListFormat', 'DisplayNames', 'Segmenter', 'DurationFormat'].forEach(function(cname) {
                    const OrigC = WIntl[cname];
                    if (typeof OrigC !== 'function') return;
                    const WrappedC = function(locales, options) {
                      const useLoc = wNeedsLoc(locales) ? '$localeEsc' : locales;
                      try { return new OrigC(useLoc, options); } catch (_) { return new OrigC(locales, options); }
                    };
                    WrappedC.prototype = OrigC.prototype;
                    if (typeof OrigC.supportedLocalesOf === 'function') {
                      WrappedC.supportedLocalesOf = wMarkNative(OrigC.supportedLocalesOf.bind(OrigC), 'supportedLocalesOf', 1);
                    }
                    wMarkNative(WrappedC, cname, 0);
                    try { Object.defineProperty(WIntl, cname, { value: WrappedC, writable: true, configurable: true }); } catch (_) {}
                  });
                }
                if (workerSelf.Number && workerSelf.Number.prototype && workerSelf.Number.prototype.toLocaleString) {
                  const origWNumToLoc = workerSelf.Number.prototype.toLocaleString;
                  workerSelf.Number.prototype.toLocaleString = wMarkNative(function(locales, options) {
                    const useLoc = wNeedsLoc(locales) ? '$localeEsc' : locales;
                    try { return origWNumToLoc.call(this, useLoc, options); } catch (_) { return origWNumToLoc.apply(this, arguments); }
                  }, 'toLocaleString', 0);
                }
                if (workerSelf.Date && workerSelf.Date.prototype) {
                  const WDate = workerSelf.Date;
                  const origWGetTzOff = WDate.prototype.getTimezoneOffset;
                  let wPartsFmt = null;
                  try {
                    if (wOrigDTF) {
                      wPartsFmt = new wOrigDTF('en-US', {
                        timeZone: '$tzIdEsc',
                        year: 'numeric',
                        month: '2-digit',
                        day: '2-digit',
                        hour: '2-digit',
                        minute: '2-digit',
                        second: '2-digit',
                        hour12: false,
                        hourCycle: 'h23'
                      });
                    }
                  } catch (_) {}
                  WDate.prototype.getTimezoneOffset = wMarkNative(function() {
                    const t = this.getTime();
                    if (!Number.isFinite(t)) return origWGetTzOff.call(this);
                    if (wPartsFmt && typeof wPartsFmt.formatToParts === 'function') {
                      try {
                        const pts = wPartsFmt.formatToParts(t);
                        let y = 1970, m = 0, d = 1, h = 0, mi = 0, s = 0;
                        for (let i = 0; i < pts.length; i++) {
                          const pt = pts[i];
                          if (pt.type === 'year') y = parseInt(pt.value, 10);
                          else if (pt.type === 'month') m = parseInt(pt.value, 10) - 1;
                          else if (pt.type === 'day') d = parseInt(pt.value, 10);
                          else if (pt.type === 'hour') h = parseInt(pt.value, 10) % 24;
                          else if (pt.type === 'minute') mi = parseInt(pt.value, 10);
                          else if (pt.type === 'second') s = parseInt(pt.value, 10);
                        }
                        const utcWall = WDate.UTC(y, m, d, h, mi, s, ((t % 1000) + 1000) % 1000);
                        return Math.round((t - utcWall) / 60000);
                      } catch (_) {}
                    }
                    return $tzOffsetMin;
                  }, 'getTimezoneOffset');
                }
                if (workerSelf.performance && typeof workerSelf.performance.now === 'function') {
                  const origWPerfNow = workerSelf.performance.now.bind(workerSelf.performance);
                  const wPerfGran = $isAppleSafari ? 1.0 : 10.0;
                  workerSelf.performance.now = wMarkNative(function() {
                    return Math.floor(origWPerfNow() * wPerfGran) / wPerfGran;
                  }, 'now');
                  const origWTimeOrigin = Number(workerSelf.performance.timeOrigin || 0);
                  if (origWTimeOrigin > 0) {
                    const coarsenedWOrigin = Math.floor(origWTimeOrigin * wPerfGran) / wPerfGran;
                    wDef(workerSelf.performance, 'timeOrigin', () => coarsenedWOrigin);
                    if (workerSelf.Performance && workerSelf.Performance.prototype) {
                      wDef(workerSelf.Performance.prototype, 'timeOrigin', () => coarsenedWOrigin);
                    }
                  }
                }

                // Worker OffscreenCanvas + WebGL hardware consistency
                const wApplyNoise = function(data) {
                  if (!data || data.length < 16) return;
                  const scanStep = Math.max(4, Math.floor(data.length / 4096) * 4);
                  const noiseStep = Math.max(4, Math.floor(data.length / 1024) * 4);
                  let firstR = -1, firstG = -1, firstB = -1;
                  let hasVariation = false;
                  let hasAlphaZero = false;
                  let hasNonZeroAlpha = false;
                  for (let i = 0; i + 3 < data.length; i += scanStep) {
                    const a = data[i + 3];
                    if (a === 0) {
                      hasAlphaZero = true;
                    } else if (a > 0) {
                      hasNonZeroAlpha = true;
                      if (firstR === -1) {
                        firstR = data[i]; firstG = data[i + 1]; firstB = data[i + 2];
                      } else if (data[i] !== firstR || data[i + 1] !== firstG || data[i + 2] !== firstB) {
                        hasVariation = true;
                        break;
                      }
                    }
                  }
                  if (!hasVariation && !(hasAlphaZero && hasNonZeroAlpha)) return;
                  let changed = 0;
                  for (let i = 0; i + 3 < data.length; i += noiseStep) {
                    if (data[i + 3] > 0) {
                      const mix = (${spec.canvasPixelSeed} + i) % 5;
                      data[i] = (data[i] ^ (((${spec.canvasDeltaR} + mix) & 3) || 1)) & 255;
                      data[i + 1] = (data[i + 1] ^ (((${spec.canvasDeltaG} + mix) & 3) || 1)) & 255;
                      data[i + 2] = (data[i + 2] ^ (((${spec.canvasDeltaB} + mix) & 3) || 1)) & 255;
                      changed++;
                    }
                  }
                  if (changed === 0) {
                    const scanLimit = Math.min(data.length - 3, 131072);
                    for (let i = 0; i < scanLimit && changed < 16; i += 4) {
                      if (data[i + 3] > 0) {
                        const mix = (${spec.canvasPixelSeed} + i) % 5;
                        data[i] = (data[i] ^ (((${spec.canvasDeltaR} + mix) & 3) || 1)) & 255;
                        data[i + 1] = (data[i + 1] ^ (((${spec.canvasDeltaG} + mix) & 3) || 1)) & 255;
                        data[i + 2] = (data[i + 2] ^ (((${spec.canvasDeltaB} + mix) & 3) || 1)) & 255;
                        changed++;
                      }
                    }
                  }
                };
                let origWOffGetImg = null;
                if (typeof workerSelf.OffscreenCanvasRenderingContext2D !== 'undefined' &&
                    workerSelf.OffscreenCanvasRenderingContext2D.prototype.getImageData) {
                  origWOffGetImg = workerSelf.OffscreenCanvasRenderingContext2D.prototype.getImageData;
                  workerSelf.OffscreenCanvasRenderingContext2D.prototype.getImageData = wMarkNative(function() {
                    const img = origWOffGetImg.apply(this, arguments);
                    if (img && img.data) wApplyNoise(img.data);
                    return img;
                  }, 'getImageData', 4);
                }
                if (typeof workerSelf.OffscreenCanvas !== 'undefined') {
                  if (workerSelf.OffscreenCanvas.prototype.convertToBlob) {
                    const origConvBlob = workerSelf.OffscreenCanvas.prototype.convertToBlob;
                    workerSelf.OffscreenCanvas.prototype.convertToBlob = wMarkNative(function() {
                      try {
                        if (this.width > 0 && this.height > 0 && this.width <= 2048 && this.height <= 2048 && origWOffGetImg) {
                          const ctx = this.getContext('2d');
                          if (ctx) {
                            const clone = new workerSelf.OffscreenCanvas(this.width, this.height);
                            const cctx = clone.getContext('2d');
                            if (cctx) {
                              const img = origWOffGetImg.call(ctx, 0, 0, this.width, this.height);
                              wApplyNoise(img.data);
                              cctx.putImageData(img, 0, 0);
                              return origConvBlob.apply(clone, arguments);
                            }
                          }
                        }
                      } catch (_) {}
                      return origConvBlob.apply(this, arguments);
                    }, 'convertToBlob', 0);
                  }
                  if (workerSelf.OffscreenCanvas.prototype.transferToImageBitmap) {
                    const origTransferBmp = workerSelf.OffscreenCanvas.prototype.transferToImageBitmap;
                    workerSelf.OffscreenCanvas.prototype.transferToImageBitmap = wMarkNative(function() {
                      try {
                        if (this.width > 0 && this.height > 0 && this.width <= 2048 && this.height <= 2048 && origWOffGetImg) {
                          const ctx = this.getContext('2d');
                          if (ctx) {
                            const img = origWOffGetImg.call(ctx, 0, 0, this.width, this.height);
                            wApplyNoise(img.data);
                            ctx.putImageData(img, 0, 0);
                          }
                        }
                      } catch (_) {}
                      return origTransferBmp.apply(this, arguments);
                    }, 'transferToImageBitmap', 0);
                  }
                }

                const wMaskGl = function(proto, isWebGl2) {
                  if (!proto) return;
                  if (proto.getParameter) {
                    const oGP = proto.getParameter;
                    proto.getParameter = wMarkNative(function(p) {
                      switch (p) {
                        case 0x9245: case 0x1F00: return '$gpuVendorEsc';
                        case 0x9246: case 0x1F01: return '$gpuRendererEsc';
                        case 0x1F02: return isWebGl2 ? '$wWebgl2VersionStr' : '$wWebglVersionStr';
                        case 0x8B8C: return isWebGl2 ? '$wWebgl2GlslStr' : '$wWebglGlslStr';
                        case 0x0D33: return ${gl.maxTextureSize};
                        case 0x84E8: return ${gl.maxRenderBufferSize};
                        case 0x851C: return ${gl.maxCubeMapSize};
                        case 0x8872: return ${gl.maxTextureUnits};
                        case 0x8B4C: return ${gl.maxVertexTextureUnits};
                        case 0x8B4D: return ${gl.maxCombinedTextureUnits};
                        case 0x8DFB: return ${gl.maxVertexUniformVectors};
                        case 0x8DFD: return ${gl.maxFragmentUniformVectors};
                        case 0x8DFC: return ${gl.maxVaryingVectors};
                        case 0x8869: return ${gl.maxVertexAttribs};
                        case 0x0D3A: return new Int32Array([${gl.maxTextureSize}, ${gl.maxTextureSize}]);
                        case 0x846D: return new Float32Array([1, $pointSizeStr]);
                        case 0x84FF: return ${gl.maxAnisotropy};
                        case 0x8824: return ${gl.maxDrawBuffers};
                        case 0x8CDF: return ${gl.maxColorAttachments};
                        case 0x8D57: return ${gl.maxSamples};
                        case 0x8073: return ${gl.max3dTextureSize};
                        case 0x88FF: return ${gl.maxArrayTextureLayers};
                        case 0x8A2F: return ${gl.maxUniformBufferBindings};
                        case 0x8A30: return ${gl.maxUniformBlockSize};
                        case 0x8B4A: return ${gl.maxVertexUniformComponents};
                        case 0x8B49: return ${gl.maxFragmentUniformComponents};
                        case 0x8B4B: return ${gl.maxVaryingVectors * 4};
                        case 0x8D6B: return 4294967295;
                        case 0x0D50: return 8;
                        case 0x0D52: case 0x0D53: case 0x0D54: case 0x0D55: return 8;
                        case 0x0D56: return 24;
                        case 0x0D57: return 8;
                      }
                      return oGP.apply(this, arguments);
                    }, 'getParameter');
                  }
                  if (proto.getShaderPrecisionFormat) {
                    const oPrec = proto.getShaderPrecisionFormat;
                    proto.getShaderPrecisionFormat = wMarkNative(function(st, pt) {
                      const r = oPrec.apply(this, arguments);
                      if (!r) return r;
                      if (pt === 0x8DF2) return { rangeMin: 127, rangeMax: 127, precision: 23 };
                      if (pt === 0x8DF1 || pt === 0x8DF0) {
                        return { rangeMin: ${gl.mediumFloatRange}, rangeMax: ${gl.mediumFloatRange}, precision: ${gl.mediumFloatPrecision} };
                      }
                      if (pt === 0x8DF5) {
                        return { rangeMin: ${gl.highIntRangeMin}, rangeMax: ${gl.highIntRangeMax}, precision: 0 };
                      }
                      if (pt === 0x8DF4 || pt === 0x8DF3) {
                        return { rangeMin: ${gl.medIntRangeMin}, rangeMax: ${gl.medIntRangeMax}, precision: 0 };
                      }
                      return r;
                    }, 'getShaderPrecisionFormat');
                  }
                  const wBlockedExts = $blockedExtsJs;
                  const wIosDisallowedExts = [
                    'EXT_disjoint_timer_query',
                    'EXT_disjoint_timer_query_webgl2',
                    'WEBGL_multi_draw',
                    'OVR_multiview2',
                    'WEBGL_compressed_texture_etc1',
                    'WEBGL_compressed_texture_s3tc',
                    'WEBGL_compressed_texture_s3tc_srgb',
                    'EXT_texture_compression_bptc',
                    'EXT_texture_compression_rgtc',
                    'KHR_parallel_shader_compile',
                    'EXT_polygon_offset_clamp',
                    'EXT_clip_control',
                    'OES_draw_buffers_indexed',
                    'EXT_depth_clamp'
                  ];
                  const wIsBlockedExt = function(e) {
                    if (!e) return false;
                    if ($isAppleSafari) {
                      return wIosDisallowedExts.indexOf(e) !== -1;
                    }
                    if (wBlockedExts.indexOf(e) !== -1) return true;
                    if (!${gl.allowDesktopS3tc}) {
                      return e === 'WEBGL_compressed_texture_s3tc' || e === 'WEBGL_compressed_texture_s3tc_srgb';
                    }
                    return false;
                  };
                  if (($isAppleSafari || !${gl.allowDesktopS3tc} || wBlockedExts.length > 0) && proto.getSupportedExtensions) {
                    const oSupW = proto.getSupportedExtensions;
                    proto.getSupportedExtensions = wMarkNative(function() {
                      const exts = oSupW.apply(this, arguments);
                      if (!Array.isArray(exts)) return exts;
                      return exts.filter(function(e) { return !wIsBlockedExt(e); });
                    }, 'getSupportedExtensions');
                  }
                  if (($isAppleSafari || !${gl.allowDesktopS3tc} || wBlockedExts.length > 0) && proto.getExtension) {
                    const oGetExtW = proto.getExtension;
                    proto.getExtension = wMarkNative(function(name) {
                      if (wIsBlockedExt(name)) return null;
                      return oGetExtW.apply(this, arguments);
                    }, 'getExtension');
                  }
                  if (proto.readPixels) {
                    const oRP = proto.readPixels;
                    proto.readPixels = wMarkNative(function(x, y, w, h, fmt, typ, rawPixels, dstOffset) {
                      const res = oRP.apply(this, arguments);
                      try {
                        const isByteBuf = rawPixels && (rawPixels instanceof Uint8Array || rawPixels instanceof Uint8ClampedArray);
                        if (isByteBuf) {
                          const off = (typeof dstOffset === 'number' && dstOffset > 0) ? dstOffset : 0;
                          const pixels = off > 0 ? rawPixels.subarray(off) : rawPixels;
                          if (pixels && pixels.length >= 16 && typeof pixels[0] === 'number') {
                            const noiseStep = Math.max(4, Math.floor(pixels.length / 1024) * 4);
                            let changed = 0;
                            for (let i = 0; i + 3 < pixels.length; i += noiseStep) {
                              if (pixels[i + 3] > 0) {
                                const mix = (${spec.canvasPixelSeed} + i) % 7;
                                pixels[i] = (pixels[i] ^ (((${spec.canvasDeltaR} + mix) & 3) || 1)) & 255;
                                pixels[i + 1] = (pixels[i + 1] ^ (((${spec.canvasDeltaG} + mix) & 3) || 1)) & 255;
                                pixels[i + 2] = (pixels[i + 2] ^ (((${spec.canvasDeltaB} + mix) & 3) || 1)) & 255;
                                changed++;
                              }
                            }
                            if (changed === 0) {
                              const lim = Math.min(pixels.length - 3, 131072);
                              for (let i = 0; i < lim && changed < 16; i += 4) {
                                if (pixels[i + 3] > 0) {
                                  const mix = (${spec.canvasPixelSeed} + i) % 7;
                                  pixels[i] = (pixels[i] ^ (((${spec.canvasDeltaR} + mix) & 3) || 1)) & 255;
                                  pixels[i + 1] = (pixels[i + 1] ^ (((${spec.canvasDeltaG} + mix) & 3) || 1)) & 255;
                                  pixels[i + 2] = (pixels[i + 2] ^ (((${spec.canvasDeltaB} + mix) & 3) || 1)) & 255;
                                  changed++;
                                }
                              }
                            }
                          }
                        }
                      } catch (_) {}
                      return res;
                    }, 'readPixels', 7);
                  }
                };
                if (typeof workerSelf.WebGLRenderingContext !== 'undefined') wMaskGl(workerSelf.WebGLRenderingContext.prototype, false);
                if (typeof workerSelf.WebGL2RenderingContext !== 'undefined') wMaskGl(workerSelf.WebGL2RenderingContext.prototype, true);
                if (!$wWebGpuSupported && wNavProto && 'gpu' in wNavProto) {
                  wDef(wNavProto, 'gpu', () => undefined);
                } else if ($wWebGpuSupported && workerSelf.navigator && workerSelf.navigator.gpu && typeof workerSelf.navigator.gpu.requestAdapter === 'function') {
                  try {
                    const wGpuProto = Object.getPrototypeOf(workerSelf.navigator.gpu);
                    const wOrigReqAdapter = workerSelf.navigator.gpu.requestAdapter.bind(workerSelf.navigator.gpu);
                    const wFakeGpuVendor = '$gpuVendorEsc'.toLowerCase();
                    const wFakeGpuDesc = '$gpuRendererEsc';
                    const wFakeGpuShort = '$wGpuShortEsc'.toLowerCase();
                    const wFakeLimits = Object.freeze($wGpuLimitsJs);
                    const wWrappedReqAdapter = wMarkNative(function(opts) {
                      const P = workerSelf.Promise || Promise;
                      return wOrigReqAdapter(opts).then(function(adapter) {
                        if (!adapter) return adapter;
                        try {
                          const wFakeInfo = Object.freeze({
                            vendor: wFakeGpuVendor,
                            architecture: wFakeGpuShort.indexOf('adreno') !== -1 ? 'adreno' : (wFakeGpuShort.indexOf('mali') !== -1 ? 'valhall' : 'rdna'),
                            device: wFakeGpuShort,
                            description: wFakeGpuDesc
                          });
                          Object.defineProperty(adapter, 'info', { get: wMarkNative(() => wFakeInfo, 'get info'), configurable: true });
                          Object.defineProperty(adapter, 'limits', { get: wMarkNative(() => wFakeLimits, 'get limits'), configurable: true });
                          Object.defineProperty(adapter, 'isFallbackAdapter', { get: wMarkNative(() => false, 'get isFallbackAdapter'), configurable: true });
                          if (typeof adapter.requestAdapterInfo === 'function') {
                            adapter.requestAdapterInfo = wMarkNative(function() { return P.resolve(wFakeInfo); }, 'requestAdapterInfo');
                          }
                          if (typeof adapter.requestDevice === 'function') {
                            const wOrigReqDev = adapter.requestDevice.bind(adapter);
                            adapter.requestDevice = wMarkNative(function(desc) {
                              return wOrigReqDev(desc).then(function(dev) {
                                if (!dev) return dev;
                                try {
                                  Object.defineProperty(dev, 'limits', { get: wMarkNative(() => wFakeLimits, 'get limits'), configurable: true });
                                  if ('adapterInfo' in dev) {
                                    Object.defineProperty(dev, 'adapterInfo', { get: wMarkNative(() => wFakeInfo, 'get adapterInfo'), configurable: true });
                                  }
                                } catch (_) {}
                                return dev;
                              });
                            }, 'requestDevice');
                          }
                        } catch (_) {}
                        return adapter;
                      });
                    }, 'requestAdapter');
                    if (wGpuProto && 'requestAdapter' in wGpuProto) {
                      Object.defineProperty(wGpuProto, 'requestAdapter', { value: wWrappedReqAdapter, configurable: true });
                    } else {
                      workerSelf.navigator.gpu.requestAdapter = wWrappedReqAdapter;
                    }
                  } catch (_) {}
                }
              } catch (_) {}
            })(typeof self !== 'undefined' ? self : this);
        """.trimIndent()
    }

    fun buildWindowHardeningScript(
        spec: PrivacyFingerprintShield.ParsedUaSpec,
        identitySeed: Long,
        timezoneId: String,
        tzOffsetMin: Int,
        targetLocale: String,
        isAppleSafari: Boolean,
        isFirefox: Boolean
    ): String {
        val localeEsc = jsEscape(targetLocale)
        val workerPreamble = buildWorkerPreambleScript(spec, identitySeed, timezoneId, tzOffsetMin, targetLocale)
        val workerPreambleJson = quoteJsString(workerPreamble)
        val isStandaloneChromium = !isAppleSafari && !isFirefox && !spec.ua.contains("; wv)")
        val heapLimitBytes = when {
            spec.deviceMemory >= 12 -> 4294705152L
            spec.deviceMemory >= 8 -> 3760000000L
            spec.deviceMemory >= 6 -> 2684354560L
            spec.deviceMemory >= 4 -> 2172649472L
            else -> 1073741824L
        }
        val baseTotalHeap = (heapLimitBytes * (0.012 + ((spec.canvasDeltaR % 9) * 0.002))).toLong()
        val baseUsedHeap = (baseTotalHeap * 0.78).toLong()
        val seedMix = kotlin.math.abs(identitySeed % 10000L)

        val androidMajorInt = spec.platformVersion.substringBefore('.').toIntOrNull() ?: 15
        val webGpuSupported = !isAppleSafari && !isFirefox && (spec.platform != "Android" || androidMajorInt >= 12)
        val fakeGpuLimitsJs = buildWebGpuLimitsJs(spec)

        return """
            // 1) Full Intl Locale Consistency (handles undefined/[] plus DisplayNames, Segmenter, DurationFormat & Number.toLocaleString)
            const needsTargetLocale = function(loc) {
              return loc === undefined || loc === null || (Array.isArray(loc) && loc.length === 0);
            };
            if (win.Intl) {
              const targetLoc = '$localeEsc';
              ['NumberFormat', 'Collator', 'RelativeTimeFormat', 'PluralRules', 'ListFormat', 'DisplayNames', 'Segmenter', 'DurationFormat'].forEach(function(cname) {
                const OrigC = win.Intl[cname];
                if (typeof OrigC !== 'function') return;
                const WrappedC = function(locales, options) {
                  const useLoc = needsTargetLocale(locales) ? targetLoc : locales;
                  try {
                    return new OrigC(useLoc, options);
                  } catch (_) {
                    return new OrigC(locales, options);
                  }
                };
                WrappedC.prototype = OrigC.prototype;
                if (typeof OrigC.supportedLocalesOf === 'function') {
                  WrappedC.supportedLocalesOf = markNative(OrigC.supportedLocalesOf.bind(OrigC), 'supportedLocalesOf', 1);
                }
                markNative(WrappedC, cname, 0);
                try {
                  Object.defineProperty(win.Intl, cname, {
                    value: WrappedC,
                    writable: true,
                    configurable: true
                  });
                } catch (_) {}
              });
            }
            if (win.Number && win.Number.prototype && win.Number.prototype.toLocaleString) {
              const origNumToLoc = win.Number.prototype.toLocaleString;
              win.Number.prototype.toLocaleString = markNative(function(locales, options) {
                const useLoc = needsTargetLocale(locales) ? '$localeEsc' : locales;
                try {
                  return origNumToLoc.call(this, useLoc, options);
                } catch (_) {
                  return origNumToLoc.apply(this, arguments);
                }
              }, 'toLocaleString', 0);
            }
            if (win.String && win.String.prototype && win.String.prototype.localeCompare) {
              const origStrLocCmp = win.String.prototype.localeCompare;
              win.String.prototype.localeCompare = markNative(function(that, locales, options) {
                const useLoc = needsTargetLocale(locales) ? '$localeEsc' : locales;
                try {
                  return origStrLocCmp.call(this, that, useLoc, options);
                } catch (_) {
                  return origStrLocCmp.apply(this, arguments);
                }
              }, 'localeCompare', 1);
            }

            // 2) OffscreenCanvas convertToBlob & transferToImageBitmap noise consistency
            if (typeof win.OffscreenCanvas !== 'undefined') {
              const origMainOffImg = win.OffscreenCanvasRenderingContext2D &&
                win.OffscreenCanvasRenderingContext2D.prototype.getImageData;
              if (win.OffscreenCanvas.prototype.convertToBlob) {
                const origMainConvBlob = win.OffscreenCanvas.prototype.convertToBlob;
                win.OffscreenCanvas.prototype.convertToBlob = markNative(function() {
                  try {
                    if (this.width > 0 && this.height > 0 && this.width <= 2048 && this.height <= 2048 && origMainOffImg) {
                      const ctx = this.getContext('2d');
                      if (ctx) {
                        const clone = new win.OffscreenCanvas(this.width, this.height);
                        const cctx = clone.getContext('2d');
                        if (cctx) {
                          const img = origMainOffImg.call(ctx, 0, 0, this.width, this.height);
                          applyPixelNoise(img.data);
                          cctx.putImageData(img, 0, 0);
                          return origMainConvBlob.apply(clone, arguments);
                        }
                      }
                    }
                  } catch (_) {}
                  return origMainConvBlob.apply(this, arguments);
                }, 'convertToBlob', 0);
              }
              if (win.OffscreenCanvas.prototype.transferToImageBitmap) {
                const origMainTransferBmp = win.OffscreenCanvas.prototype.transferToImageBitmap;
                win.OffscreenCanvas.prototype.transferToImageBitmap = markNative(function() {
                  try {
                    if (this.width > 0 && this.height > 0 && this.width <= 2048 && this.height <= 2048 && origMainOffImg) {
                      const ctx = this.getContext('2d');
                      if (ctx) {
                        const img = origMainOffImg.call(ctx, 0, 0, this.width, this.height);
                        applyPixelNoise(img.data);
                        ctx.putImageData(img, 0, 0);
                      }
                    }
                  } catch (_) {}
                  return origMainTransferBmp.apply(this, arguments);
                }, 'transferToImageBitmap', 0);
              }
            }

            // 3) Web Worker & Blob-Worker Shield Injection (Prevents Window vs Worker Mismatch)
            const workerShieldPreamble = $workerPreambleJson;
            const blobSourceMap = new WeakMap();
            const blobUrlSources = new Map();

            if (typeof win.Blob === 'function') {
              const OrigBlob = win.Blob;
              const WrappedBlob = markNative(function(parts, options) {
                const instance = new OrigBlob(parts, options);
                try {
                  if (Array.isArray(parts) && parts.length > 0 && parts.length <= 64) {
                    let allStr = true;
                    let totalLen = 0;
                    for (let i = 0; i < parts.length; i++) {
                      if (typeof parts[i] !== 'string') { allStr = false; break; }
                      totalLen += parts[i].length;
                      if (totalLen > 1500000) { allStr = false; break; }
                    }
                    if (allStr) {
                      const typeStr = (options && options.type ? String(options.type) : '').toLowerCase();
                      if (!typeStr || typeStr.indexOf('javascript') !== -1 || typeStr.indexOf('ecmascript') !== -1 || typeStr === 'text/plain') {
                        blobSourceMap.set(instance, { code: parts.join(''), type: (options && options.type) || 'application/javascript' });
                      }
                    }
                  }
                } catch (_) {}
                return instance;
              }, 'Blob');
              WrappedBlob.prototype = OrigBlob.prototype;
              try {
                Object.defineProperty(win, 'Blob', { value: WrappedBlob, writable: true, configurable: true });
              } catch (_) {}

              if (win.URL && typeof win.URL.createObjectURL === 'function') {
                const origCreateObjUrl = win.URL.createObjectURL.bind(win.URL);
                win.URL.createObjectURL = markNative(function(obj) {
                  const url = origCreateObjUrl(obj);
                  try {
                    if (obj && blobSourceMap.has(obj)) {
                      if (blobUrlSources.size > 80) {
                        const firstKey = blobUrlSources.keys().next().value;
                        if (firstKey) blobUrlSources.delete(firstKey);
                      }
                      blobUrlSources.set(url, blobSourceMap.get(obj));
                    }
                  } catch (_) {}
                  return url;
                }, 'createObjectURL');

                if (typeof win.URL.revokeObjectURL === 'function') {
                  const origRevoke = win.URL.revokeObjectURL.bind(win.URL);
                  win.URL.revokeObjectURL = markNative(function(url) {
                    try { blobUrlSources.delete(url); } catch (_) {}
                    return origRevoke(url);
                  }, 'revokeObjectURL');
                }
              }

              const patchWorkerTarget = function(scriptUrl, options) {
                const urlStr = (scriptUrl && typeof scriptUrl === 'object' && 'href' in scriptUrl)
                  ? String(scriptUrl.href)
                  : String(scriptUrl || '');
                if (urlStr.startsWith('blob:') && blobUrlSources.has(urlStr)) {
                  const entry = blobUrlSources.get(urlStr);
                  const patchedBlob = new OrigBlob([workerShieldPreamble + '\n' + entry.code], { type: 'application/javascript' });
                  return win.URL.createObjectURL(patchedBlob);
                }
                if (urlStr.startsWith('data:')) {
                  const commaIdx = urlStr.indexOf(',');
                  if (commaIdx !== -1) {
                    const meta = urlStr.slice(5, commaIdx).toLowerCase();
                    const payload = urlStr.slice(commaIdx + 1);
                    const rawCode = meta.indexOf(';base64') !== -1 ? win.atob(payload) : decodeURIComponent(payload);
                    const patchedBlob = new OrigBlob([workerShieldPreamble + '\n' + rawCode], { type: 'application/javascript' });
                    return win.URL.createObjectURL(patchedBlob);
                  }
                }
                return scriptUrl;
              };

              if (typeof win.Worker === 'function') {
                const OrigWorker = win.Worker;
                const WrappedWorker = markNative(function(scriptUrl, options) {
                  try {
                    return new OrigWorker(patchWorkerTarget(scriptUrl, options), options);
                  } catch (_) {}
                  return new OrigWorker(scriptUrl, options);
                }, 'Worker');
                WrappedWorker.prototype = OrigWorker.prototype;
                try {
                  Object.defineProperty(win, 'Worker', { value: WrappedWorker, writable: true, configurable: true });
                } catch (_) {}
              }

              if (typeof win.SharedWorker === 'function') {
                const OrigSharedWorker = win.SharedWorker;
                const WrappedSharedWorker = markNative(function(scriptUrl, options) {
                  try {
                    return new OrigSharedWorker(patchWorkerTarget(scriptUrl, options), options);
                  } catch (_) {}
                  return new OrigSharedWorker(scriptUrl, options);
                }, 'SharedWorker');
                WrappedSharedWorker.prototype = OrigSharedWorker.prototype;
                try {
                  Object.defineProperty(win, 'SharedWorker', { value: WrappedSharedWorker, writable: true, configurable: true });
                } catch (_) {}
              }
            }

            // 4) Chromium WebView vs Standalone Chrome Masking & Performance Memory Consistency
            if ($isStandaloneChromium) {
              try {
                if (typeof win.chrome === 'undefined' || win.chrome === null) {
                  const chromeNavStartMs = Date.now() - 240;
                  const chromeOnloadMs = chromeNavStartMs + 205;
                  const stubChrome = {
                    app: { isInstalled: false, InstallState: { DISABLED: 'disabled', INSTALLED: 'installed', NOT_INSTALLED: 'not_installed' }, RunningState: { CANNOT_RUN: 'cannot_run', READY_TO_RUN: 'ready_to_run', RUNNING: 'running' } },
                    csi: markNative(function() { return { startE: chromeNavStartMs, onloadT: chromeOnloadMs, pageT: 240.5, tran: 15 }; }, 'csi'),
                    loadTimes: markNative(function() {
                      return {
                        requestTime: chromeNavStartMs / 1000,
                        startLoadTime: (chromeNavStartMs + 10) / 1000,
                        commitLoadTime: (chromeNavStartMs + 90) / 1000,
                        finishDocumentLoadTime: (chromeNavStartMs + 180) / 1000,
                        finishLoadTime: chromeOnloadMs / 1000,
                        firstPaintTime: (chromeNavStartMs + 120) / 1000,
                        navigationType: 'Other',
                        wasFetchedViaSpdy: true,
                        wasNpnNegotiated: true,
                        npnNegotiatedProtocol: 'h2'
                      };
                    }, 'loadTimes')
                  };
                  Object.defineProperty(win, 'chrome', { value: stubChrome, writable: true, enumerable: true, configurable: true });
                }
              } catch (_) {}

              try {
                if (typeof win.Notification === 'undefined') {
                  const FakeNotif = markNative(function(title, opts) {
                    this.title = String(title || '');
                    this.body = (opts && opts.body) || '';
                  }, 'Notification');
                  FakeNotif.prototype.close = markNative(function() {}, 'close');
                  FakeNotif.prototype.addEventListener = markNative(function() {}, 'addEventListener');
                  FakeNotif.prototype.removeEventListener = markNative(function() {}, 'removeEventListener');
                  FakeNotif.prototype.dispatchEvent = markNative(function() { return true; }, 'dispatchEvent');
                  Object.defineProperty(FakeNotif, 'permission', { get: markNative(() => 'default', 'get permission'), configurable: true });
                  Object.defineProperty(FakeNotif, 'maxActions', { get: markNative(() => 2, 'get maxActions'), configurable: true });
                  FakeNotif.requestPermission = markNative(function() { return (win.Promise || Promise).resolve('default'); }, 'requestPermission');
                  Object.defineProperty(win, 'Notification', { value: FakeNotif, writable: true, configurable: true });
                }
              } catch (_) {}
            }

            if ($isAppleSafari && win.Navigator && win.Navigator.prototype) {
              try {
                Object.defineProperty(win.Navigator.prototype, 'vibrate', { value: undefined, configurable: true });
              } catch (_) {}
            }

            if (win.performance && !($isAppleSafari || $isFirefox)) {
              try {
                const memStart = Date.now();
                const memObj = {
                  get jsHeapSizeLimit() { return $heapLimitBytes; },
                  get totalJSHeapSize() {
                    const drift = ((Date.now() - memStart) % 13) * 4096;
                    return $baseTotalHeap + drift;
                  },
                  get usedJSHeapSize() {
                    const drift = ((Date.now() - memStart) % 11) * 2048;
                    return $baseUsedHeap + drift;
                  }
                };
                attachProtoAndTag(memObj, null, 'MemoryInfo');
                def(win.performance, 'memory', () => memObj);
              } catch (_) {}
            }

            // 5) Live Dynamic Battery Drain/Charge, Quantized Connection Jitter & VisualViewport Consistency
            const sessionEpochMs = Date.now();
            const baseBatLevel = ${String.format(Locale.US, "%.2f", spec.batteryLevel)};
            const isBatCharging = ${spec.batteryCharging};
            const mahScale = Math.max(0.55, Math.min(1.6, ${spec.batteryMah} / 4800.0));
            const getLiveBatteryLevel = function() {
              const elapsedSec = Math.max(0, (Date.now() - sessionEpochMs) / 1000.0);
              if (isBatCharging) {
                const gain = Math.floor(elapsedSec / (52.0 * mahScale)) * 0.01;
                return Number(Math.min(1.0, baseBatLevel + gain).toFixed(2));
              }
              const drop = Math.floor(elapsedSec / (210.0 * mahScale)) * 0.01;
              return Number(Math.max(0.05, baseBatLevel - drop).toFixed(2));
            };
            const getLiveBatTime = function() {
              const lvl = getLiveBatteryLevel();
              if (isBatCharging) {
                return lvl >= 1.0 ? 0 : Math.max(120, Math.round((1.0 - lvl) * 4600 * mahScale));
              }
              return Math.max(900, Math.round(lvl * 31000 * mahScale));
            };

            if (!($isAppleSafari || $isFirefox) && win.navigator) {
              try {
                const baseRtt = ${spec.netRttMs};
                const baseDl = ${String.format(Locale.US, "%.2f", spec.netDownlinkMbps)};
                const connTypeStr = '${if (spec.canvasPixelSeed % 3 == 0) "wifi" else "cellular"}';
                const liveConn = {
                  ${if (spec.isMobile) "type: connTypeStr," else ""}
                  effectiveType: '4g',
                  get rtt() {
                    const bucket = Math.floor((Date.now() - sessionEpochMs) / 22000);
                    const delta = (((bucket * 37 + ${seedMix}) % 3) - 1) * 25;
                    const q = Math.round((baseRtt + delta) / 25) * 25;
                    return Math.max(25, Math.min(200, q));
                  },
                  get downlink() {
                    const bucket = Math.floor((Date.now() - sessionEpochMs) / 22000);
                    const delta = (((bucket * 19 + ${seedMix}) % 7) - 3) * 0.15;
                    const q = Math.round(Math.max(1.2, baseDl + delta) * 20) / 20;
                    return Number(q.toFixed(2));
                  },
                  downlinkMax: 100,
                  saveData: false,
                  onchange: null,
                  ${if (spec.isMobile) "ontypechange: null," else ""}
                  addEventListener: markNative(function() {}, 'addEventListener', 2),
                  removeEventListener: markNative(function() {}, 'removeEventListener', 2)
                };
                attachProtoAndTag(liveConn, win.NetworkInformation ? win.NetworkInformation.prototype : null, 'NetworkInformation');
                def(win.Navigator ? win.Navigator.prototype : win.navigator, 'connection', () => liveConn);

                const liveBatObj = {
                  charging: isBatCharging,
                  get chargingTime() { return isBatCharging ? getLiveBatTime() : Infinity; },
                  get dischargingTime() { return isBatCharging ? Infinity : getLiveBatTime(); },
                  get level() { return getLiveBatteryLevel(); },
                  onchargingchange: null,
                  onchargingtimechange: null,
                  ondischargingtimechange: null,
                  onlevelchange: null,
                  addEventListener: markNative(function() {}, 'addEventListener', 2),
                  removeEventListener: markNative(function() {}, 'removeEventListener', 2)
                };
                attachProtoAndTag(liveBatObj, win.BatteryManager ? win.BatteryManager.prototype : null, 'BatteryManager');
                const liveGetBattery = markNative(function() {
                  return (win.Promise || Promise).resolve(liveBatObj);
                }, 'getBattery', 0);
                if (win.Navigator && win.Navigator.prototype) {
                  Object.defineProperty(win.Navigator.prototype, 'getBattery', {
                    value: liveGetBattery,
                    enumerable: true,
                    configurable: true
                  });
                }
              } catch (_) {}
            }

            if (win.visualViewport) {
              try {
                const vvProto = Object.getPrototypeOf(win.visualViewport);
                if (vvProto) {
                  def(vvProto, 'width', () => ${spec.screenWidth});
                  def(vvProto, 'height', () => ${PrivacyFingerprintShield.computeEffectiveInnerHeight(spec, identitySeed)});
                  def(vvProto, 'scale', () => 1);
                  def(vvProto, 'offsetLeft', () => 0);
                  def(vvProto, 'offsetTop', () => 0);
                }
              } catch (_) {}
            }

            // 6) WebGPU Adapter Hardware Masking, Engine Peripherals & Performance Timer Coarsening
            if (win.performance && typeof win.performance.now === 'function') {
              try {
                const origPerfNow = win.performance.now.bind(win.performance);
                const perfGran = $isAppleSafari ? 1.0 : 10.0;
                win.performance.now = markNative(function() {
                  return Math.floor(origPerfNow() * perfGran) / perfGran;
                }, 'now');
                const origTimeOrigin = Number(win.performance.timeOrigin || 0);
                if (origTimeOrigin > 0) {
                  const coarsenedOrigin = Math.floor(origTimeOrigin * perfGran) / perfGran;
                  def(win.performance, 'timeOrigin', () => coarsenedOrigin);
                  if (win.Performance && win.Performance.prototype) {
                    def(win.Performance.prototype, 'timeOrigin', () => coarsenedOrigin);
                  }
                }
              } catch (_) {}
            }
            if (typeof win.Event !== 'undefined' && win.Event.prototype) {
              try {
                const tsDesc = Object.getOwnPropertyDescriptor(win.Event.prototype, 'timeStamp');
                if (tsDesc && typeof tsDesc.get === 'function') {
                  const origTsGet = tsDesc.get;
                  const tsGran = $isAppleSafari ? 1.0 : 10.0;
                  Object.defineProperty(win.Event.prototype, 'timeStamp', {
                    get: markNative(function() {
                      const v = origTsGet.call(this);
                      return (typeof v === 'number' && Number.isFinite(v)) ? (Math.floor(v * tsGran) / tsGran) : v;
                    }, 'get timeStamp'),
                    enumerable: tsDesc.enumerable,
                    configurable: true
                  });
                }
              } catch (_) {}
            }
            if (typeof win.PerformanceEntry !== 'undefined' && win.PerformanceEntry.prototype) {
              try {
                const peGran = $isAppleSafari ? 1.0 : 10.0;
                ['startTime', 'duration'].forEach(function(peProp) {
                  const peDesc = Object.getOwnPropertyDescriptor(win.PerformanceEntry.prototype, peProp);
                  if (peDesc && typeof peDesc.get === 'function') {
                    const origPeGet = peDesc.get;
                    Object.defineProperty(win.PerformanceEntry.prototype, peProp, {
                      get: markNative(function() {
                        const v = origPeGet.call(this);
                        return (typeof v === 'number' && Number.isFinite(v)) ? (Math.floor(v * peGran) / peGran) : v;
                      }, 'get ' + peProp),
                      enumerable: peDesc.enumerable,
                      configurable: true
                    });
                  }
                });
              } catch (_) {}
            }
            if (typeof win.PerformanceResourceTiming !== 'undefined' && win.PerformanceResourceTiming.prototype) {
              try {
                const nhDesc = Object.getOwnPropertyDescriptor(win.PerformanceResourceTiming.prototype, 'nextHopProtocol');
                if (nhDesc && typeof nhDesc.get === 'function') {
                  const origNhGet = nhDesc.get;
                  Object.defineProperty(win.PerformanceResourceTiming.prototype, 'nextHopProtocol', {
                    get: markNative(function() {
                      const v = origNhGet.call(this);
                      const nm = this && this.name ? String(this.name) : '';
                      if (nm.indexOf('https://') === 0 && (v === 'http/1.1' || !v)) {
                        return 'h2';
                      }
                      return v;
                    }, 'get nextHopProtocol'),
                    enumerable: nhDesc.enumerable,
                    configurable: true
                  });
                }
              } catch (_) {}
            }
            if (typeof win.Screen !== 'undefined' && win.Screen.prototype && 'isExtended' in win.Screen.prototype) {
              def(win.Screen.prototype, 'isExtended', () => false);
            }
            if (win.navigator && typeof win.navigator.getInstalledRelatedApps === 'function') {
              try {
                win.navigator.getInstalledRelatedApps = markNative(function() {
                  return (win.Promise || Promise).resolve([]);
                }, 'getInstalledRelatedApps');
              } catch (_) {}
            }
            const hideSurfaceProp = function(targetObj, propName) {
              if (!targetObj) return;
              try {
                if (propName in targetObj) {
                  let deleted = false;
                  try { deleted = delete targetObj[propName]; } catch (_) { deleted = false; }
                  if (!deleted || (propName in targetObj)) {
                    def(targetObj, propName, () => undefined);
                  }
                }
              } catch (_) {}
            };
            if ($isAppleSafari || $isFirefox) {
              if (win.Navigator && win.Navigator.prototype) {
                [
                  'usb', 'hid', 'serial', 'bluetooth', 'keyboard', 'xr', 'managed', 'devicePosture',
                  'ink', 'scheduling', 'windowControlsOverlay', 'webkitTemporaryStorage',
                  'webkitPersistentStorage', 'clearAppBadge', 'setAppBadge', 'storageBuckets',
                  'virtualKeyboard', 'contacts', 'getInstalledRelatedApps', 'presentation',
                  'vibrate', 'requestMIDIAccess', 'deprecatedRunAdAuctionEnforcesKAnonymity',
                  'adAuctionComponents', 'canLoadAdAuctionFencedFrame', 'joinAdInterestGroup',
                  'leaveAdInterestGroup', 'runAdAuction', 'updateAdInterestGroups',
                  'cpuPerformance', 'ml', 'webkitGetUserMedia'
                ].forEach(function(apiProp) {
                  hideSurfaceProp(win.Navigator.prototype, apiProp);
                  hideSurfaceProp(win.navigator, apiProp);
                });
              }
              [
                'webkitSpeechRecognition', 'SpeechRecognition', 'webkitSpeechGrammarList',
                'SpeechGrammarList', 'SpeechRecognitionEvent', 'SpeechRecognitionErrorEvent',
                'BarcodeDetector', 'EyeDropper', 'showOpenFilePicker', 'showSaveFilePicker',
                'showDirectoryPicker', 'FileSystemHandle', 'FileSystemFileHandle',
                'FileSystemDirectoryHandle', 'IdleDetector', 'Keyboard', 'KeyboardLayoutMap',
                'NavigatorManagedData', 'USB', 'HID', 'Serial', 'Bluetooth',
                'NetworkInformation', 'BatteryManager', 'Presentation', 'PresentationRequest',
                'documentPictureInPicture', 'DocumentPictureInPicture',
                'webkitRequestFileSystem', 'webkitResolveLocalFileSystemURL'
              ].forEach(function(globalProp) {
                hideSurfaceProp(win, globalProp);
              });
              if ($isAppleSafari) {
                ['Notification', 'SharedWorker'].forEach(function(iosDiffProp) {
                  hideSurfaceProp(win, iosDiffProp);
                });
              }
            } else {
              if (${spec.isMobile}) {
                if (win.Navigator && win.Navigator.prototype) {
                  ['keyboard', 'managed', 'devicePosture'].forEach(function(mobStripProp) {
                    hideSurfaceProp(win.Navigator.prototype, mobStripProp);
                    hideSurfaceProp(win.navigator, mobStripProp);
                  });
                }
                ['Keyboard', 'KeyboardLayoutMap', 'NavigatorManagedData'].forEach(function(mobGlobalProp) {
                  hideSurfaceProp(win, mobGlobalProp);
                });
              }
              if (!$isStandaloneChromium) {
                [
                  'chrome', 'EyeDropper', 'showOpenFilePicker', 'showSaveFilePicker',
                  'showDirectoryPicker', 'documentPictureInPicture', 'DocumentPictureInPicture',
                  'USB', 'HID', 'Serial'
                ].forEach(function(oemStripProp) {
                  hideSurfaceProp(win, oemStripProp);
                });
                if (win.Navigator && win.Navigator.prototype) {
                  ['usb', 'hid', 'serial', 'windowControlsOverlay', 'ink'].forEach(function(navStrip) {
                    hideSurfaceProp(win.Navigator.prototype, navStrip);
                  });
                }
              }
            }
            if (!$webGpuSupported && win.Navigator && win.Navigator.prototype && 'gpu' in win.Navigator.prototype) {
              def(win.Navigator.prototype, 'gpu', () => undefined);
            } else if ($webGpuSupported && win.navigator && win.navigator.gpu && typeof win.navigator.gpu.requestAdapter === 'function') {
              try {
                const gpuProto = Object.getPrototypeOf(win.navigator.gpu);
                const origReqAdapter = win.navigator.gpu.requestAdapter.bind(win.navigator.gpu);
                const fakeGpuVendor = '${jsEscape(spec.gpuVendor)}'.toLowerCase();
                const fakeGpuDesc = '${jsEscape(spec.gpuRenderer)}';
                const fakeGpuShort = '${jsEscape(spec.gpuShortName)}'.toLowerCase();
                const fakeGpuLimits = Object.freeze($fakeGpuLimitsJs);
                const wrappedReqAdapter = markNative(function(opts) {
                  const P = win.Promise || Promise;
                  return origReqAdapter(opts).then(function(adapter) {
                    if (!adapter) return adapter;
                    try {
                      const fakeInfo = Object.freeze({
                        vendor: fakeGpuVendor,
                        architecture: fakeGpuShort.indexOf('adreno') !== -1 ? 'adreno' : (fakeGpuShort.indexOf('mali') !== -1 ? 'valhall' : 'rdna'),
                        device: fakeGpuShort,
                        description: fakeGpuDesc
                      });
                      Object.defineProperty(adapter, 'info', { get: markNative(() => fakeInfo, 'get info'), configurable: true });
                      Object.defineProperty(adapter, 'limits', { get: markNative(() => fakeGpuLimits, 'get limits'), configurable: true });
                      Object.defineProperty(adapter, 'isFallbackAdapter', { get: markNative(() => false, 'get isFallbackAdapter'), configurable: true });
                      if (typeof adapter.requestAdapterInfo === 'function') {
                        adapter.requestAdapterInfo = markNative(function() { return P.resolve(fakeInfo); }, 'requestAdapterInfo');
                      }
                      if (typeof adapter.requestDevice === 'function') {
                        const origReqDevice = adapter.requestDevice.bind(adapter);
                        adapter.requestDevice = markNative(function(desc) {
                          return origReqDevice(desc).then(function(device) {
                            if (!device) return device;
                            try {
                              Object.defineProperty(device, 'limits', { get: markNative(() => fakeGpuLimits, 'get limits'), configurable: true });
                              if ('adapterInfo' in device) {
                                Object.defineProperty(device, 'adapterInfo', { get: markNative(() => fakeInfo, 'get adapterInfo'), configurable: true });
                              }
                            } catch (_) {}
                            return device;
                          });
                        }, 'requestDevice');
                      }
                    } catch (_) {}
                    return adapter;
                  });
                }, 'requestAdapter');
                if (gpuProto && 'requestAdapter' in gpuProto) {
                  Object.defineProperty(gpuProto, 'requestAdapter', { value: wrappedReqAdapter, configurable: true });
                } else {
                  win.navigator.gpu.requestAdapter = wrappedReqAdapter;
                }
              } catch (_) {}
            }
        """.trimIndent()
    }

    fun buildMotionSensorScript(
        identitySeed: Long,
        isMobile: Boolean,
        isAppleSafari: Boolean
    ): String {
        val seedMix = kotlin.math.abs(identitySeed % 10000L)
        return """
            const motionListeners = new Set();
            const orientListeners = new Set();
            const orientAbsListeners = new Set();
            let motionPropHandler = null;
            let orientPropHandler = null;
            let orientAbsPropHandler = null;
            let sensorTimerId = null;

            const baseBeta = 36 + (${seedMix % 19});
            const baseGamma = -2.2 + (${(seedMix / 7) % 45}) * 0.1;
            const baseAlpha = 45 + (${(seedMix / 13) % 270});
            let sensorPhase = (${seedMix % 97}) * 0.1;

            const emitSyntheticMotionAndOrientation = function() {
              if (!$isMobile) return;
              sensorPhase += 0.27;
              const jBeta = Math.sin(sensorPhase) * 0.18 + Math.cos(sensorPhase * 1.7) * 0.07;
              const jGamma = Math.cos(sensorPhase * 1.3) * 0.16;
              const jAlpha = Math.sin(sensorPhase * 0.8) * 0.22;
              const beta = Number((baseBeta + jBeta).toFixed(4));
              const gamma = Number((baseGamma + jGamma).toFixed(4));
              const alpha = Number((((baseAlpha + jAlpha) % 360 + 360) % 360).toFixed(4));

              if (orientListeners.size > 0 || typeof orientPropHandler === 'function') {
                let oEvt;
                try {
                  oEvt = new win.DeviceOrientationEvent('deviceorientation', {
                    alpha: alpha, beta: beta, gamma: gamma, absolute: false
                  });
                } catch (_) {
                  oEvt = {
                    type: 'deviceorientation', alpha: alpha, beta: beta, gamma: gamma, absolute: false,
                    timeStamp: win.performance ? win.performance.now() : Date.now(), target: win, currentTarget: win
                  };
                }
                if (typeof orientPropHandler === 'function') {
                  try { orientPropHandler.call(win, oEvt); } catch (_) {}
                }
                orientListeners.forEach(function(fn) {
                  try { fn.call(win, oEvt); } catch (_) {}
                });
              }

              if (orientAbsListeners.size > 0 || typeof orientAbsPropHandler === 'function') {
                let oaEvt;
                try {
                  oaEvt = new win.DeviceOrientationEvent('deviceorientationabsolute', {
                    alpha: alpha, beta: beta, gamma: gamma, absolute: true
                  });
                } catch (_) {
                  oaEvt = {
                    type: 'deviceorientationabsolute', alpha: alpha, beta: beta, gamma: gamma, absolute: true,
                    timeStamp: win.performance ? win.performance.now() : Date.now(), target: win, currentTarget: win
                  };
                }
                if (typeof orientAbsPropHandler === 'function') {
                  try { orientAbsPropHandler.call(win, oaEvt); } catch (_) {}
                }
                orientAbsListeners.forEach(function(fn) {
                  try { fn.call(win, oaEvt); } catch (_) {}
                });
              }

              if (motionListeners.size > 0 || typeof motionPropHandler === 'function') {
                const rad = Math.PI / 180;
                const gx = Number((9.80665 * Math.sin(gamma * rad) + Math.sin(sensorPhase * 2.1) * 0.014).toFixed(5));
                const gy = Number((9.80665 * Math.sin(beta * rad) + Math.cos(sensorPhase * 1.9) * 0.016).toFixed(5));
                const gz = Number((9.80665 * Math.cos(beta * rad) * Math.cos(gamma * rad) + Math.sin(sensorPhase * 1.5) * 0.012).toFixed(5));
                const accel = {
                  x: Number((Math.sin(sensorPhase * 2.1) * 0.014).toFixed(5)),
                  y: Number((Math.cos(sensorPhase * 1.9) * 0.016).toFixed(5)),
                  z: Number((Math.sin(sensorPhase * 1.5) * 0.012).toFixed(5))
                };
                const rotRate = {
                  alpha: Number((Math.cos(sensorPhase) * 0.25).toFixed(4)),
                  beta: Number((Math.sin(sensorPhase * 1.4) * 0.22).toFixed(4)),
                  gamma: Number((Math.cos(sensorPhase * 1.1) * 0.19).toFixed(4))
                };
                let mEvt;
                try {
                  mEvt = new win.DeviceMotionEvent('devicemotion', {
                    acceleration: accel,
                    accelerationIncludingGravity: { x: gx, y: gy, z: gz },
                    rotationRate: rotRate,
                    interval: 16
                  });
                } catch (_) {
                  mEvt = {
                    type: 'devicemotion',
                    acceleration: accel,
                    accelerationIncludingGravity: { x: gx, y: gy, z: gz },
                    rotationRate: rotRate,
                    interval: 16,
                    timeStamp: win.performance ? win.performance.now() : Date.now(),
                    target: win,
                    currentTarget: win
                  };
                }
                if (typeof motionPropHandler === 'function') {
                  try { motionPropHandler.call(win, mEvt); } catch (_) {}
                }
                motionListeners.forEach(function(fn) {
                  try { fn.call(win, mEvt); } catch (_) {}
                });
              }
            };

            const syncSensorPump = function() {
              if (!$isMobile) return;
              const active = motionListeners.size > 0 || orientListeners.size > 0 || orientAbsListeners.size > 0 ||
                typeof motionPropHandler === 'function' || typeof orientPropHandler === 'function' || typeof orientAbsPropHandler === 'function';
              if (active && sensorTimerId === null) {
                setTimeout(emitSyntheticMotionAndOrientation, 18);
                sensorTimerId = setInterval(function() {
                  if (win.document && win.document.hidden) return;
                  emitSyntheticMotionAndOrientation();
                }, 250);
              } else if (!active && sensorTimerId !== null) {
                clearInterval(sensorTimerId);
                sensorTimerId = null;
              }
            };

            const origWinAddEvt = win.addEventListener.bind(win);
            const origWinRemEvt = win.removeEventListener ? win.removeEventListener.bind(win) : null;
            win.addEventListener = markNative(function(type, listener, options) {
              if (type === 'devicemotion') {
                if ($isMobile && typeof listener === 'function') {
                  motionListeners.add(listener);
                  syncSensorPump();
                }
                return;
              }
              if (type === 'deviceorientation') {
                if ($isMobile && typeof listener === 'function') {
                  orientListeners.add(listener);
                  syncSensorPump();
                }
                return;
              }
              if (type === 'deviceorientationabsolute') {
                if ($isMobile && typeof listener === 'function') {
                  orientAbsListeners.add(listener);
                  syncSensorPump();
                }
                return;
              }
              return origWinAddEvt(type, listener, options);
            }, 'addEventListener');

            if (origWinRemEvt) {
              win.removeEventListener = markNative(function(type, listener, options) {
                if (type === 'devicemotion') { motionListeners.delete(listener); syncSensorPump(); return; }
                if (type === 'deviceorientation') { orientListeners.delete(listener); syncSensorPump(); return; }
                if (type === 'deviceorientationabsolute') { orientAbsListeners.delete(listener); syncSensorPump(); return; }
                return origWinRemEvt(type, listener, options);
              }, 'removeEventListener');
            }

            try {
              Object.defineProperty(win, 'ondevicemotion', {
                get: () => motionPropHandler,
                set: (fn) => { motionPropHandler = typeof fn === 'function' ? fn : null; syncSensorPump(); },
                configurable: true
              });
              Object.defineProperty(win, 'ondeviceorientation', {
                get: () => orientPropHandler,
                set: (fn) => { orientPropHandler = typeof fn === 'function' ? fn : null; syncSensorPump(); },
                configurable: true
              });
              Object.defineProperty(win, 'ondeviceorientationabsolute', {
                get: () => orientAbsPropHandler,
                set: (fn) => { orientAbsPropHandler = typeof fn === 'function' ? fn : null; syncSensorPump(); },
                configurable: true
              });
            } catch (_) {}

            if ($isAppleSafari) {
              try {
                if (win.DeviceMotionEvent && typeof win.DeviceMotionEvent.requestPermission === 'function') {
                  win.DeviceMotionEvent.requestPermission = markNative(function() { return (win.Promise || Promise).resolve('granted'); }, 'requestPermission');
                }
                if (win.DeviceOrientationEvent && typeof win.DeviceOrientationEvent.requestPermission === 'function') {
                  win.DeviceOrientationEvent.requestPermission = markNative(function() { return (win.Promise || Promise).resolve('granted'); }, 'requestPermission');
                }
              } catch (_) {}
            }
        """.trimIndent()
    }

    private fun quoteJsString(raw: String): String {
        val sb = StringBuilder(raw.length + 32)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '<' -> sb.append("\\u003C")
                '>' -> sb.append("\\u003E")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
