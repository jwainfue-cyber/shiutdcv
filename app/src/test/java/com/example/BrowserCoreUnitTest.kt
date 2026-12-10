package com.example

import com.example.browser.PhoneCatalog
import com.example.browser.PrivacyFingerprintShield
import com.example.browser.ProxyParser
import com.example.browser.UrlUtils
import com.example.browser.UserAgentProvider
import com.example.data.model.PhoneBrand
import com.example.data.model.PhoneOsFamily
import com.example.data.model.UserAgentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCoreUnitTest {

    @Test
    fun phoneCatalog_coversAllMajorAndroidAndIosVersions() {
        val osFamilies = PhoneCatalog.profiles.map { it.osFamily }.toSet()
        assertTrue(PhoneOsFamily.ANDROID_16 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_15 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_14 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_13 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_12 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_11 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_10 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_9 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_8 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_7 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_6 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_5 in osFamilies)
        assertTrue(PhoneOsFamily.ANDROID_4_4 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_18 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_17 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_16 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_15 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_14 in osFamilies)
        assertTrue(PhoneOsFamily.IOS_LEGACY in osFamilies)
        assertTrue(PhoneCatalog.profiles.size >= 70)
    }

    @Test
    fun userAgentProvider_generatesNonEmptyForAllEmulatedTypes() {
        UserAgentType.entries.filter { it != UserAgentType.DEFAULT }.forEach { type ->
            val (ua, label) = UserAgentProvider.generateUserAgent(type)
            assertTrue("Expected UA for $type", ua.startsWith("Mozilla/5.0"))
            assertTrue("Expected label for $type", label.isNotBlank())
        }
        val picked = UserAgentProvider.pickRandomByFilter(PhoneOsFamily.ANDROID_15, PhoneBrand.SAMSUNG)
        assertNotNull(picked)
    }

    @Test
    fun proxyParser_parsesHostPortAndCredentials() {
        val basic = ProxyParser.parse("192.168.1.10:8080")
        assertNotNull(basic)
        assertEquals("192.168.1.10", basic?.host)
        assertEquals(8080, basic?.port)

        val auth = ProxyParser.parse("http://proxy.example.com:3128:alice:s3cr3t")
        assertNotNull(auth)
        assertEquals("proxy.example.com", auth?.host)
        assertEquals(3128, auth?.port)
        assertEquals("alice", auth?.username)
        assertEquals("s3cr3t", auth?.password)
        assertEquals(com.example.browser.TunnelProtocol.HTTP, auth?.protocol)

        val socks = ProxyParser.parse("socks5://bob:pw123@10.20.30.40:1080")
        assertNotNull(socks)
        assertEquals("10.20.30.40", socks?.host)
        assertEquals(1080, socks?.port)
        assertEquals("bob", socks?.username)
        assertEquals("pw123", socks?.password)
        assertEquals(com.example.browser.TunnelProtocol.SOCKS5, socks?.protocol)
        assertEquals("socks5://10.20.30.40:1080:bob:pw123", socks?.toDisplayString(includeCredentials = true))

        val httpsProxy = ProxyParser.parse("https://secure.proxy.net:8443")
        assertNotNull(httpsProxy)
        assertEquals(com.example.browser.TunnelProtocol.HTTPS, httpsProxy?.protocol)
        assertEquals("https://secure.proxy.net:8443", httpsProxy?.toDisplayString())

        assertNull(ProxyParser.parse("invalid_proxy"))
        assertNull(ProxyParser.parse("127.0.0.1:99999"))
    }

    @Test
    fun urlAndCookieUtils_workCorrectly() {
        assertEquals("https://facebook.com", UrlUtils.normalizeInputToUrl("facebook.com"))
        assertEquals("https://www.google.com/search?q=blast%20browser", UrlUtils.normalizeInputToUrl("blast browser"))
        assertEquals(
            "100012345",
            UrlUtils.extractCookieValue("datr=abc; c_user=100012345; xs=xyz", "c_user")
        )
        assertNull(UrlUtils.extractCookieValue("datr=abc", "c_user"))
    }

    @Test
    fun privacyFingerprintShield_parsesProfilesAndBuildsHardeningScript() {
        val androidSpecA = PrivacyFingerprintShield.parseUaProfile(PrivacyFingerprintShield.MASKED_DEFAULT_UA, 111L)
        val androidSpecB = PrivacyFingerprintShield.parseUaProfile(PrivacyFingerprintShield.MASKED_DEFAULT_UA, 9999888L)
        assertEquals("Android", androidSpecA.platform)
        assertEquals("SM-S938B", androidSpecA.model)
        assertTrue(androidSpecA.isMobile)
        assertEquals("Linux armv8l", androidSpecA.jsPlatform)
        assertTrue(androidSpecA.gpuRenderer != "Generic GPU")
        assertTrue(androidSpecA.gpuVendor != "Generic Inc.")
        assertTrue(androidSpecA.audioMicId != androidSpecB.audioMicId)

        val iosUa = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.4 Mobile/15E148 Safari/604.1"
        val iosSpec = PrivacyFingerprintShield.parseUaProfile(iosUa, 222L)
        assertEquals("iOS", iosSpec.platform)
        assertEquals("18.4", iosSpec.platformVersion)
        assertEquals("iPhone", iosSpec.jsPlatform)
        assertEquals("Apple Computer, Inc.", iosSpec.jsVendor)
        assertEquals("Apple GPU", iosSpec.gpuRenderer)

        val winUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Safari/537.36"
        val winSpec = PrivacyFingerprintShield.parseUaProfile(winUa, 333L)
        assertEquals("Windows", winSpec.platform)
        assertEquals("Win32", winSpec.jsPlatform)
        assertEquals(0, winSpec.maxTouchPoints)

        val script = PrivacyFingerprintShield.buildDocumentStartScript(iosUa, 444L)
        assertTrue(script.contains("hardwareConcurrency"))
        assertTrue(script.contains("deviceMemory"))
        assertTrue(script.contains("enumerateDevices"))
        assertTrue(script.contains("getBattery"))
        assertTrue(script.contains("Apple GPU"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("userAgentData"))
        assertTrue(script.contains("BaseAudioContext"))
        assertTrue(script.contains("OfflineAudioContext"))

        val deGeo = PrivacyFingerprintShield.IpGeoOverride(countryCode = "DE", city = "Berlin")
        val deScript = PrivacyFingerprintShield.buildDocumentStartScript(
            userAgentString = PrivacyFingerprintShield.MASKED_DEFAULT_UA,
            identitySeed = 555L,
            timezoneId = "Europe/Berlin",
            ipGeo = deGeo
        )
        assertTrue(deScript.contains("en-US"))
        assertTrue(deScript.contains("Google US English"))
        assertTrue(deScript.contains("maxComputeInvocationsPerWorkgroup"))
        assertTrue(deScript.contains("adapter.requestDevice"))
        assertTrue(deScript.contains("parseSpoofedDateStr"))
        assertTrue(deScript.contains("aspect-ratio"))
        assertTrue(deScript.contains("device-aspect-ratio"))
        assertTrue(deScript.contains("prefers-contrast"))
        assertTrue(deScript.contains("getOutputTimestamp"))
        assertTrue(deScript.contains("getConfiguration"))
        assertTrue(deScript.contains("getStats"))
        assertTrue(deScript.contains("applyTextMetricsScale"))
        assertTrue(deScript.contains("fontBoundingBoxAscent"))
        assertTrue(deScript.contains("PerformanceEntry"))
        assertTrue(deScript.contains("isExtended"))
        assertTrue(deScript.contains("'keyboard', 'managed', 'devicePosture'"))
        assertTrue(deScript.contains("adjustRangeFontDomRect"))
        assertTrue(deScript.contains("wrapCanvasDrawText('fillText')"))
        assertTrue(deScript.contains("wrapCanvasDrawText('strokeText')"))
        assertTrue(deScript.contains("nextHopProtocol"))
        assertTrue(deScript.contains("getSupportedConstraints"))
        assertTrue(deScript.contains("voiceschanged"))
        assertTrue(deScript.contains("shieldChildFrames"))
        assertTrue(deScript.contains("insertAdjacentHTML"))
        assertTrue(deScript.contains("spoofPersisted"))
        assertTrue(deScript.contains("type: connTypeStr"))
        assertTrue(deScript.contains("attachProtoAndTag"))
        assertTrue(deScript.contains("isBlockedLocalProbeUrl"))
        assertTrue(deScript.contains("transferToImageBitmap"))
        assertTrue(deScript.contains("NetworkInformation"))
        assertTrue(deScript.contains("BatteryManager"))
        assertTrue(deScript.contains("MemoryInfo"))
        assertTrue(deScript.contains("NavigatorUAData"))

        val winDesktopScript = PrivacyFingerprintShield.buildDocumentStartScript(
            userAgentString = winUa,
            identitySeed = 333L
        )
        assertTrue(!winDesktopScript.contains("type: connTypeStr"))
        assertTrue(!winDesktopScript.contains("ontypechange:"))
        assertTrue(winDesktopScript.contains("return ${winSpec.screenHeight - 40};"))
        assertTrue(winDesktopScript.contains("ontouchstart"))
        assertTrue(winDesktopScript.contains("if (!spoofingMobile && true)"))

        val macUa = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        val macSpec = PrivacyFingerprintShield.parseUaProfile(macUa, 444L)
        val macScript = PrivacyFingerprintShield.buildDocumentStartScript(
            userAgentString = macUa,
            identitySeed = 444L
        )
        assertTrue(macScript.contains("return ${(macSpec.screenHeight - 85).coerceAtLeast(480)};"))
        assertTrue(macScript.contains("const getEffAvailTop = function() {\n                      return 25;"))

        val winWorkerScript = com.example.browser.AdvancedAntiDetectShield.buildWorkerPreambleScript(
            spec = winSpec,
            identitySeed = 333L,
            timezoneId = "America/New_York",
            tzOffsetMin = 240,
            targetLocale = "en-US"
        )
        assertTrue(winWorkerScript.contains("wEstimateFn"))
        assertTrue(winWorkerScript.contains("persisted"))
        assertTrue(winWorkerScript.contains("wAttachProtoAndTag"))
        assertTrue(winWorkerScript.contains("wIsBlockedLocalUrl"))
        assertTrue(winWorkerScript.contains("transferToImageBitmap"))
        assertTrue(winWorkerScript.contains("wMarkNative(WrappedC, cname, 0)"))
        assertTrue(!winWorkerScript.contains("ontypechange:"))

        val mobWorkerScript = com.example.browser.AdvancedAntiDetectShield.buildWorkerPreambleScript(
            spec = androidSpecA,
            identitySeed = 111L,
            timezoneId = "Asia/Dhaka",
            tzOffsetMin = -360,
            targetLocale = "en-US"
        )
        assertTrue(mobWorkerScript.contains("ontypechange:"))

        val random1 = UserAgentProvider.pickRandomMobileProfile(excludeModelCode = "SM-S938B")
        assertTrue(random1.modelCode != "SM-S938B")
        assertTrue(!random1.osFamily.isDesktop)
    }

    @Test
    fun localHeaderSanitizer_stripsTrackingAndCarrierHeaders() {
        val profile = com.example.browser.RequestSanitizerProfile(
            browserId = "b_test",
            shieldEnabled = true,
            userAgent = PrivacyFingerprintShield.MASKED_DEFAULT_UA,
            acceptLanguage = "en-US,en;q=0.9"
        )
        val rawHeaders = listOf(
            "Host" to "tracker.example.net",
            "X-Requested-With" to "com.example",
            "X-Client-Data" to "CIW2yQEIpbbJAQ==",
            "X-Chrome-Connected" to "source=Chrome",
            "DNT" to "1",
            "Sec-GPC" to "1",
            "X-Forwarded-For" to "203.0.113.9",
            "X-ProxyUser-IP" to "203.0.113.9",
            "True-Client-IP" to "203.0.113.9",
            "Via" to "1.1 proxy",
            "Device-Memory" to "8",
            "DPR" to "2.75",
            "Viewport-Width" to "412",
            "Save-Data" to "on",
            "Sec-CH-DPR" to "2.75",
            "Referer" to "https://origin.example.com/private/account?token=secret99",
            "Accept" to "text/html"
        )
        val sanitized = com.example.browser.LocalHeaderSanitizerProxy.sanitizeHttpHeaders(rawHeaders, profile)
        val headerMap = sanitized.toMap()
        val lowerNames = sanitized.map { it.first.lowercase() }.toSet()
        assertTrue("host" in lowerNames)
        assertTrue("accept" in lowerNames)
        assertTrue("x-requested-with" !in lowerNames)
        assertTrue("x-client-data" !in lowerNames)
        assertTrue("x-chrome-connected" !in lowerNames)
        assertTrue("dnt" !in lowerNames)
        assertTrue("sec-gpc" !in lowerNames)
        assertTrue("x-forwarded-for" !in lowerNames)
        assertTrue("x-proxyuser-ip" !in lowerNames)
        assertTrue("true-client-ip" !in lowerNames)
        assertTrue("via" !in lowerNames)
        assertTrue("device-memory" !in lowerNames)
        assertTrue("dpr" !in lowerNames)
        assertTrue("viewport-width" !in lowerNames)
        assertTrue("save-data" !in lowerNames)
        assertTrue("sec-ch-dpr" !in lowerNames)
        assertEquals("https://origin.example.com/", headerMap["Referer"])

        val sameOriginSanitized = com.example.browser.LocalHeaderSanitizerProxy.sanitizeHttpHeaders(
            listOf(
                "Host" to "origin.example.com",
                "Referer" to "https://origin.example.com/feed/items"
            ),
            profile
        ).toMap()
        assertEquals("https://origin.example.com/feed/items", sameOriginSanitized["Referer"])

        val respHeaders = listOf(
            "Content-Type" to "text/html; charset=utf-8",
            "Alt-Svc" to "h3=\":443\"; ma=86400",
            "NEL" to "{\"report_to\":\"default\"}",
            "Report-To" to "{\"group\":\"default\"}",
            "Reporting-Endpoints" to "default=\"https://example.com/r\"",
            "Accept-CH" to "Device-Memory, DPR, Sec-CH-UA-Model",
            "Critical-CH" to "Sec-CH-UA-Model",
            "Set-Cookie" to "a=1; Path=/",
            "Set-Cookie" to "b=2; Path=/"
        )
        val cleanResp = com.example.browser.LocalHeaderSanitizerProxy.sanitizeResponseHeaders(respHeaders, profile)
        val cleanRespLower = cleanResp.map { it.first.lowercase() }
        assertTrue("content-type" in cleanRespLower)
        assertEquals(2, cleanResp.count { it.first.equals("Set-Cookie", ignoreCase = true) })
        assertTrue("alt-svc" !in cleanRespLower)
        assertTrue("nel" !in cleanRespLower)
        assertTrue("report-to" !in cleanRespLower)
        assertTrue("reporting-endpoints" !in cleanRespLower)
        assertTrue("accept-ch" !in cleanRespLower)
        assertTrue("critical-ch" !in cleanRespLower)

        assertTrue(
            com.example.browser.LocalHeaderSanitizerProxy.isLocalNetworkProbeBlocked(
                "127.0.0.1:9222",
                emptyList(),
                profile
            )
        )
        assertTrue(
            com.example.browser.LocalHeaderSanitizerProxy.isLocalNetworkProbeBlocked(
                "169.254.169.254",
                emptyList(),
                profile
            )
        )
        assertTrue(
            com.example.browser.LocalHeaderSanitizerProxy.isLocalNetworkProbeBlocked(
                "192.168.1.1",
                listOf("Origin" to "https://tracker.example.com"),
                profile
            )
        )
        assertTrue(
            !com.example.browser.LocalHeaderSanitizerProxy.isLocalNetworkProbeBlocked(
                "192.168.1.1",
                emptyList(),
                profile
            )
        )
        assertTrue(
            !com.example.browser.LocalHeaderSanitizerProxy.isLocalNetworkProbeBlocked(
                "example.com",
                listOf("Origin" to "https://tracker.example.com"),
                profile
            )
        )
    }

    @Test
    fun instagramAutoSignupHelper_detectsUrlsAndBuildsScripts() {
        assertTrue(com.example.browser.InstagramAutoSignupHelper.isInstagramUrl("https://www.instagram.com/accounts/emailsignup/"))
        assertTrue(com.example.browser.InstagramAutoSignupHelper.isInstagramUrl("https://m.instagram.com/"))
        assertTrue(!com.example.browser.InstagramAutoSignupHelper.isInstagramUrl("https://www.google.com/"))

        val onScript = com.example.browser.InstagramAutoSignupHelper.buildInstallScript(true)
        assertTrue(onScript.contains("window.__blastAutoSignupEnabled = true"))
        assertTrue(onScript.contains("sign up with email"))
        assertTrue(onScript.contains("enter the confirmation code"))
        assertTrue(onScript.contains("create a password"))
        assertTrue(onScript.contains("what's your birthday"))
        assertTrue(onScript.contains("what's your name"))
        assertTrue(onScript.contains("create a username"))
        assertTrue(onScript.contains("i agree"))
        assertTrue(onScript.contains("performSafeBlankTap"))
        assertTrue(onScript.contains("performSubtleMicroSwipe"))
        assertTrue(onScript.contains("isPointClearOfInteractive"))
        assertTrue(onScript.contains("elStateMap = new WeakMap()"))

        val offScript = com.example.browser.InstagramAutoSignupHelper.buildToggleFlagScript(false)
        assertTrue(offScript.contains("window.__blastAutoSignupEnabled = false"))
    }

    @Test
    fun freeTunnelManager_parsesCustomProxyPoolFormats() {
        val raw = """
            # comment line
            198.51.100.10:8080
            https://203.0.113.5:8443
            socks5://user1:pass1@192.0.2.7:1080
            198.51.100.22:3128:user2:pass2
            invalid_entry
        """.trimIndent()

        val nodes = com.example.browser.FreeTunnelManager.parseNodeList(raw)
        assertEquals(4, nodes.size)

        assertEquals(com.example.browser.TunnelProtocol.HTTP, nodes[0].protocol)
        assertEquals("198.51.100.10", nodes[0].host)
        assertEquals(8080, nodes[0].port)

        assertEquals(com.example.browser.TunnelProtocol.HTTPS, nodes[1].protocol)
        assertEquals("203.0.113.5", nodes[1].host)
        assertEquals(8443, nodes[1].port)

        assertEquals(com.example.browser.TunnelProtocol.SOCKS5, nodes[2].protocol)
        assertEquals("192.0.2.7", nodes[2].host)
        assertEquals(1080, nodes[2].port)
        assertEquals("user1", nodes[2].username)
        assertEquals("pass1", nodes[2].password)

        assertEquals(com.example.browser.TunnelProtocol.HTTP, nodes[3].protocol)
        assertEquals("198.51.100.22", nodes[3].host)
        assertEquals(3128, nodes[3].port)
        assertEquals("user2", nodes[3].username)
        assertEquals("pass2", nodes[3].password)

        val geoNode = nodes[0].copy(country = "Germany", countryCode = "DE")
        assertTrue(geoNode.countryDisplay.contains("Germany"))
        assertTrue(geoNode.shortCountryDisplay.contains("DE"))
    }
}
