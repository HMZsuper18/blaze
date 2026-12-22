package com.hamzah.blaze.transfer

import android.content.Context
import org.json.JSONObject

class TransferPeerStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("blaze_transfer_peers", Context.MODE_PRIVATE)

    fun isTrusted(fingerprint: String): Boolean =
        prefs.contains(TransferProtocol.normalizeFingerprint(fingerprint))

    fun all(): Map<String, TransferPeer> {
        val result = LinkedHashMap<String, TransferPeer>()
        for ((key, value) in prefs.all) {
            if (value !is String) continue
            runCatching {
                val obj = JSONObject(value)
                val fp = TransferProtocol.normalizeFingerprint(key)
                if (!TransferProtocol.isValidFingerprint(fp)) return@runCatching
                result[fp] = TransferPeer(
                    fingerprint = fp,
                    name = obj.optString("name"),
                    model = obj.optString("model"),
                    lastSeen = obj.optLong("lastSeen", 0L)
                )
            }
        }
        return result
    }

    fun trust(fingerprint: String, name: String, model: String) {
        val fp = TransferProtocol.normalizeFingerprint(fingerprint)
        if (!TransferProtocol.isValidFingerprint(fp)) return
        val obj = JSONObject().apply {
            put("name", TransferProtocol.sanitizePeerName(name))
            put("model", TransferProtocol.sanitizeModel(model))
            put("lastSeen", System.currentTimeMillis())
        }
        prefs.edit().putString(fp, obj.toString()).apply()
    }

    fun forget(fingerprint: String) {
        prefs.edit().remove(TransferProtocol.normalizeFingerprint(fingerprint)).apply()
    }
}
