package com.haodaer.cinema.a

/**
 * 轻账号同步合并 + 端到端加密纯逻辑（无 Android 依赖，可 JVM 离线验）。
 * 合并全在客户端：历史按剧 updated 新者胜封顶100；追更并集 + 墓碑。
 * 密码不上传：本机 PBKDF2 派生两把分离的钥——auth 钥只作登录凭证，
 * enc 钥只在本机 AES-GCM 加解密，服务器只存密文，谁也看不见观看记录。
 */
object PureSync {
    const val HISTORY_CAP = 100
    const val FOLLOW_CAP = 500

    data class Hist(val id: String, val episode: Int, val position: Long, val updated: Long)
    data class Fol(val id: String, val t: Long)

    fun mergeHistory(a: List<Hist>, b: List<Hist>): List<Hist> {
        val map = LinkedHashMap<String, Hist>()
        for (h in a + b) {
            if (h.id.isEmpty()) continue
            val cur = map[h.id]
            if (cur == null || h.updated > cur.updated) map[h.id] = h
        }
        return map.values.sortedByDescending { it.updated }.take(HISTORY_CAP)
    }

    /** 返回 (保留的追更, 保留的墓碑)。 */
    fun mergeFollows(
        a: List<Fol>, b: List<Fol>,
        tombA: Map<String, Long>, tombB: Map<String, Long>
    ): Pair<List<Fol>, Map<String, Long>> {
        val tomb = HashMap<String, Long>()
        for ((k, v) in tombA + tombB) {
            val cur = tomb[k]
            if (cur == null || v > cur) tomb[k] = v
        }
        val map = LinkedHashMap<String, Fol>()
        for (f in a + b) {
            if (f.id.isEmpty()) continue
            val cur = map[f.id]
            if (cur == null || f.t > cur.t) map[f.id] = f
        }
        val follows = map.values
            .filter { f -> tomb[f.id]?.let { f.t > it } ?: true }
            .sortedByDescending { it.t }
            .take(FOLLOW_CAP)
        val keptTomb = tomb.filter { (k, v) -> map[k]?.let { v >= it.t } ?: true }
        return follows to keptTomb
    }

    const val PBKDF2_ITER = 200000
    const val PRODUCT = "a" // 统一轻账号分产品存密文：g/i/a/p 各一份，互不串

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    fun unhex(s: String): ByteArray =
        ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** 密码+salt+用途标签派生 256 位钥。auth/enc 标签不同，两钥互不推导。 */
    fun deriveKey(password: String, saltHex: String, label: String): ByteArray {
        val spec = javax.crypto.spec.PBEKeySpec(
            password.toCharArray(),
            unhex(saltHex) + label.toByteArray(Charsets.UTF_8),
            PBKDF2_ITER, 256
        )
        return javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    /** AES-GCM 加密，返回 (iv, ct) 均 Base64。AAD 绑账号+产品，密文挪窝解不开。 */
    fun encrypt(encKey: ByteArray, user: String, plaintext: String): Pair<String, String> {
        val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(encKey, "AES"),
            javax.crypto.spec.GCMParameterSpec(128, iv)
        )
        cipher.updateAAD("$user|$PRODUCT|v2".toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return java.util.Base64.getEncoder().encodeToString(iv) to
            java.util.Base64.getEncoder().encodeToString(ct)
    }

    /** 解密失败（密码不对/密文损坏）返回 null，调用方绝不覆盖云端。 */
    fun decrypt(encKey: ByteArray, user: String, ivB64: String, ctB64: String): String? =
        runCatching {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(encKey, "AES"),
                javax.crypto.spec.GCMParameterSpec(
                    128, java.util.Base64.getDecoder().decode(ivB64)
                )
            )
            cipher.updateAAD("$user|$PRODUCT|v2".toByteArray(Charsets.UTF_8))
            String(
                cipher.doFinal(java.util.Base64.getDecoder().decode(ctB64)),
                Charsets.UTF_8
            )
        }.getOrNull()

    /** 账号校验与 Worker normUser 同口径（小写化后 3-32 位字母数字下划线连字符）。 */
    fun validUser(raw: String): String? {
        val t = raw.trim().lowercase()
        if (t.length !in 3..32) return null
        return if (t.all { it.isLetterOrDigit() || it == '_' || it == '-' }) t else null
    }
}
