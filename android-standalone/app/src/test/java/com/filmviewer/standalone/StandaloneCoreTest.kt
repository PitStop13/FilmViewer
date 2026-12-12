package com.filmviewer.standalone

import com.filmviewer.standalone.data.jam.JamParticipantStatus
import com.filmviewer.standalone.data.jam.JamPeer
import com.filmviewer.standalone.data.jam.JamProtocolSupport
import com.filmviewer.standalone.data.jam.MqttWebSocketCodec
import com.filmviewer.standalone.data.network.DomainRecoveryService
import com.filmviewer.standalone.data.network.StreamingClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandaloneCoreTest {

    @Test
    fun domainRecovery_normalizesAndValidatesCandidates() {
        assertEquals("streamingcommunityz.gg", DomainRecoveryService.normalizeDomain("https://WWW.StreamingCommunityZ.gg/it/movies?a=1"))
        assertEquals("streamingunity.to", DomainRecoveryService.normalizeDomain("streamingunity.to:443/it"))
        assertNull(DomainRecoveryService.normalizeDomain("   "))

        assertTrue(DomainRecoveryService.isValidCandidateShape("streamingcommunityz.gg"))
        assertTrue(DomainRecoveryService.isValidCandidateShape("streamingunity.tv"))
        assertFalse(DomainRecoveryService.isValidCandidateShape("sub.streamingcommunityz.gg"))
        assertFalse(DomainRecoveryService.isValidCandidateShape("evil-site.com"))
    }

    @Test
    fun domainRecovery_extractsCandidatesFromTelegramHtml() {
        val html = """
            <html><body>
              <div class="tgme_widget_message_text">
                Nuovo indirizzo ufficiale:
                <a href="https://t.me/s/Streaming_community_sito">channel</a>
                <a href="https://streamingcommunityz.gg/it">https://streamingcommunityz.gg/</a>
                Backup: <code>streamingunity.tv</code> e falso link https://google.com
              </div>
            </body></html>
        """.trimIndent()

        val candidates = DomainRecoveryService.extractCandidatesFromHtml(html)
        assertEquals(listOf("streamingcommunityz.gg", "streamingunity.tv"), candidates)
    }

    @Test
    fun inertiaParser_extractsVersionAndTitleSummary() {
        val pageJson = JSONObject().apply {
            put("version", "v2026-12-01")
            put("props", JSONObject().apply {
                put("title", JSONObject().apply {
                    put("id", 4242L)
                    put("slug", "interstellar")
                    put("name", "Interstellar")
                    put("type", "movie")
                    put("score", "8.7")
                    put("release_date", "2014-11-07")
                    put("quality", "4K")
                })
            })
        }.toString().replace("\"", "&quot;")

        val html = """<html><body><div id="app" data-page="$pageJson"></div></body></html>"""
        assertEquals("v2026-12-01", DomainRecoveryService.extractInertiaVersion(html))

        val parsed = StreamingClient.extractInertiaProps(html)
        assertNotNull(parsed)
        assertEquals("v2026-12-01", parsed!!.first)
        val summary = StreamingClient.parseTitleSummary(parsed.second.getJSONObject("title"), "streamingcommunityz.gg")
        assertNotNull(summary)
        assertEquals(4242L, summary!!.id)
        assertEquals("Interstellar", summary.name)
        assertEquals("2014", summary.year)
        assertFalse(summary.isTv)
    }

    @Test
    fun vixCloudParser_buildsPlaylistUrlWithTokensAndB1Flag() {
        val embedHtml = """
            <html><script>
              window.video = { id: 987654, name: 'Test' };
              window.masterPlaylist = {
                params: { 'token': 'abc123XYZ', 'expires': '1799999999', },
                url: 'https://vixcloud.co/playlist/987654'
              };
              window.canPlayFHD = true;
            </script></html>
        """.trimIndent()
        val embedUrl = "https://vixcloud.co/embed/987654?token=abc&canPlayFHD=1&scz=1&lang=it"

        val normal = StreamingClient.parseVixCloudEmbed(embedHtml, embedUrl, addB1 = false)
        assertTrue(normal.startsWith("https://vixcloud.co/playlist/987654?"))
        assertTrue(normal.contains("token=abc123XYZ"))
        assertTrue(normal.contains("expires=1799999999"))
        assertTrue(normal.contains("h=1"))
        assertTrue(normal.contains("scz=1"))
        assertFalse(normal.contains("b=1"))

        val withB1 = StreamingClient.parseVixCloudEmbed(embedHtml, embedUrl, addB1 = true)
        assertTrue(withB1.contains("b=1"))
    }

    @Test
    fun mqttCodec_encodesConnectAndDecodesPublish() {
        val connectBytes = MqttWebSocketCodec.encodeConnect("fv_and_123456").toByteArray()
        assertEquals(0x10, connectBytes[0].toInt() and 0xFF) // CONNECT fixed header

        val topic = "filmviewer/jam/v1/654321"
        val json = """{"type":"PLAY","time":42.5}"""
        val publishBytes = MqttWebSocketCodec.encodePublish(topic, json).toByteArray()
        val decoded = MqttWebSocketCodec.decodePackets(publishBytes)

        assertEquals(1, decoded.size)
        assertEquals(MqttWebSocketCodec.TYPE_PUBLISH, decoded[0].type)
        assertEquals(topic, decoded[0].topic)
        assertEquals(json, decoded[0].payload)
    }

    @Test
    fun inertiaParser_parsesArrayTitlesFromArchiveAndSearch() {
        val pageJson = JSONObject().apply {
            put("version", "v2026-12-11")
            put("props", JSONObject().apply {
                put("totalCount", 120)
                put("titles", org.json.JSONArray().apply {
                    put(JSONObject().apply {
                        put("id", 77L)
                        put("slug", "breaking-bad")
                        put("name", "Breaking Bad")
                        put("type", "tv")
                        put("score", "9.5")
                        put("release_date", "2008-01-20")
                    })
                })
            })
        }.toString().replace("\"", "&quot;")

        val html = """<html><body><div id="app" data-page="$pageJson"></div></body></html>"""
        val parsed = StreamingClient.extractInertiaProps(html)
        assertNotNull(parsed)
        val props = parsed!!.second
        val arr = props.optJSONArray("titles")
        assertNotNull(arr)
        assertEquals(1, arr!!.length())
        val item = StreamingClient.parseTitleSummary(arr.getJSONObject(0), "streamingcommunityz.place")
        assertNotNull(item)
        assertTrue(item!!.isTv)
        assertEquals("Breaking Bad", item.name)
    }

    @Test
    fun parseTitleSummary_prefersFullCoverOverCoverMobile() {
        val raw = JSONObject().apply {
            put("id", 99L)
            put("slug", "test-show")
            put("name", "Test Show")
            put("type", "tv")
            put("images", org.json.JSONArray().apply {
                put(JSONObject().apply {
                    put("type", "cover_mobile")
                    put("filename", "mobile_thumb.jpg")
                })
                put(JSONObject().apply {
                    put("type", "cover")
                    put("filename", "full_cover.jpg")
                })
                put(JSONObject().apply {
                    put("type", "poster")
                    put("filename", "full_poster.jpg")
                })
            })
        }
        val summary = StreamingClient.parseTitleSummary(raw, "streamingcommunityz.gg")
        assertNotNull(summary)
        assertEquals("https://cdn.streamingcommunityz.gg/images/full_cover.jpg", summary!!.coverUrl)
        assertEquals("https://cdn.streamingcommunityz.gg/images/full_cover.jpg", summary.heroImage)
    }

    @Test
    fun vixCloudParser_detectsFlexibleCanPlayFhdFormats() {
        val embedHtml = """
            <script>
              window.video = { id: 555111, name: 'FHD' };
              window.canPlayFHD = 1;
              window.masterPlaylist = {
                params: { 'token': 'tok', 'expires': '1800000000' },
                url: 'https://vixcloud.co/playlist/555111'
              };
            </script>
        """.trimIndent()
        val url = StreamingClient.parseVixCloudEmbed(embedHtml, "https://vixcloud.co/embed/555111", addB1 = false)
        assertTrue(url.contains("h=1"))
    }

    @Test
    fun mqttStreamDecoder_handlesFragmentedAndMultiPacketFrames() {
        val p1 = MqttWebSocketCodec.encodePublish("filmviewer/jam/v1/111222", """{"type":"PLAY","time":1.0}""").toByteArray()
        val p2 = MqttWebSocketCodec.encodePublish("filmviewer/jam/v1/111222", """{"type":"PAUSE","time":9.5}""").toByteArray()
        val merged = p1 + p2
        val mid = p1.size + 4

        val decoder = MqttWebSocketCodec.StreamDecoder()
        val firstBatch = decoder.feed(merged.copyOfRange(0, mid))
        assertEquals(1, firstBatch.size)
        assertTrue(firstBatch[0].payload.contains("\"PLAY\""))

        val secondBatch = decoder.feed(merged.copyOfRange(mid, merged.size))
        assertEquals(1, secondBatch.size)
        assertTrue(secondBatch[0].payload.contains("\"PAUSE\""))
    }

    @Test
    fun jamProtocol_prunesStalePeersAndChecksDriftAndReadyState() {
        val now = 100_000L
        val peers = mapOf(
            "fresh" to JamPeer("fresh", "Luca", isHost = true, lastSeenMs = now - 5_000L),
            "stale" to JamPeer("stale", "Marco", isHost = false, lastSeenMs = now - 25_000L)
        )
        val (kept, removed) = JamProtocolSupport.pruneStalePeers(peers, now)
        assertEquals(1, kept.size)
        assertTrue(kept.containsKey("fresh"))
        assertEquals(1, removed.size)
        assertEquals("stale", removed[0].clientId)

        assertTrue(
            JamProtocolSupport.shouldCorrectDrift(
                remotePlaying = true,
                localPlaying = true,
                remoteTimeSec = 52.0,
                localTimeSec = 49.0,
                driftThresholdSec = 1.5,
                nowMs = now,
                lastDriftFixMs = now - 3_000L
            )
        )
        assertFalse(
            JamProtocolSupport.shouldCorrectDrift(
                remotePlaying = true,
                localPlaying = false,
                remoteTimeSec = 52.0,
                localTimeSec = 49.0,
                driftThresholdSec = 1.5,
                nowMs = now,
                lastDriftFixMs = now - 3_000L
            )
        )

        assertFalse(
            JamProtocolSupport.areAllAcceptedPeersReady(
                mapOf("a" to JamParticipantStatus.READY, "b" to JamParticipantStatus.LOADING),
                initiatorLocalReady = true
            )
        )
        assertTrue(
            JamProtocolSupport.areAllAcceptedPeersReady(
                mapOf("a" to JamParticipantStatus.READY, "b" to JamParticipantStatus.DECLINED),
                initiatorLocalReady = true
            )
        )

        val proposalJson = JSONObject().apply {
            put("type", "movie")
            put("id", "4242")
            put("slug", "matrix")
            put("title", "The Matrix")
            put("poster", "/api/image/poster123.jpg")
            put("startTime", 120)
        }
        val parsed = JamProtocolSupport.parseProposalMedia(proposalJson, "streamingcommunityz.gg")
        assertNotNull(parsed)
        assertEquals(4242L, parsed!!.id)
        assertEquals(120L, parsed.startTimeSec)
        assertEquals("https://cdn.streamingcommunityz.gg/images/poster123.jpg", parsed.poster)
    }
}
