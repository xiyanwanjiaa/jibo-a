package com.haodaer.cinema.a

import org.json.JSONArray
import org.json.JSONObject

/**
 * 极播A 轻账号同步（端到端加密）：自有账号（不用红果账号），统一账号 I/G/A/P 分产品存密文。
 * 密码不上传、不存服务器：本机 PBKDF2 派生 auth 钥登录、enc 钥 AES-GCM 加密，
 * Worker 只存密文+版本号，合并全在客户端——服务器和我们都看不见观看记录。
 * 忘记密码无找回，云端密文解不开（本机记录保留，换新账号重新同步）。
 */
object Sync {
    private const val BASE = "https://jibo-g-sync.1210614916.workers.dev"

    private fun post(path: String, body: JSONObject): Pair<Int, JSONObject?> {
        var conn: java.net.HttpURLConnection? = null
        return try {
            conn = (java.net.URL(BASE + path).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText() ?: ""
            }.getOrDefault("")
            code to runCatching { JSONObject(resp) }.getOrNull()
        } catch (e: Exception) {
            DiagLog.log("同步", "请求异常 $path ${e.javaClass.simpleName}")
            -1 to null
        } finally {
            conn?.disconnect()
        }
    }

    private fun errOf(code: Int, obj: JSONObject?, fallback: String): String =
        obj?.optString("error")?.takeIf { it.isNotEmpty() }
            ?: if (code == -1) "连不上同步服务，检查网络后再试" else fallback

    /**
     * 注册或登录。注册本机生成 salt；登录先取 salt。两条路都只发 auth 钥，密码不出本机。
     * 成功存 token+enc 钥并立即同步一轮。后台线程调用。
     */
    fun loginOrRegister(store: Store, userRaw: String, password: String, register: Boolean): String {
        val user = PureSync.validUser(userRaw)
            ?: return "账号要 3-32 位字母数字下划线"
        if (password.length < 6) return "密码至少 6 位"
        val saltHex: String
        if (register) {
            saltHex = PureSync.hex(ByteArray(16).also { java.security.SecureRandom().nextBytes(it) })
        } else {
            val (sCode, sObj) = post("/salt", JSONObject().put("u", user))
            saltHex = sObj?.optString("salt").orEmpty()
            if (sCode != 200 || saltHex.length != 32) {
                return errOf(sCode, sObj, "登录失败，稍后再试")
            }
        }
        val authHex = PureSync.hex(PureSync.deriveKey(password, saltHex, "auth"))
        val encKey = PureSync.deriveKey(password, saltHex, "enc")
        val body = JSONObject().put("u", user).put("auth", authHex)
        if (register) body.put("salt", saltHex)
        val (code, obj) = post(if (register) "/register" else "/login", body)
        val token = obj?.optString("token").orEmpty()
        if (code != 200 || token.isEmpty()) {
            return errOf(code, obj, if (register) "注册失败，稍后再试" else "登录失败，稍后再试")
        }
        store.syncUser = user
        store.syncToken = token
        store.syncEncKey = java.util.Base64.getEncoder().encodeToString(encKey)
        DiagLog.log("同步", "${if (register) "注册" else "登录"}成功（端到端加密）")
        val note = syncNow(store)
        return if (note.startsWith("已同步")) {
            "${if (register) "注册" else "登录"}成功，$note"
        } else {
            "${if (register) "注册" else "登录"}成功，但$note"
        }
    }

    fun logout(store: Store) {
        val token = store.syncToken
        store.syncToken = ""
        store.syncUser = ""
        store.syncEncKey = ""
        if (token.isNotEmpty()) post("/logout", JSONObject().put("token", token))
        DiagLog.log("同步", "已退出登录（本机历史追更保留，加密钥已清）")
    }

    private fun parseRemote(
        store: Store, obj: JSONObject
    ): Triple<List<HistoryEntry>, List<Pair<Drama, Long>>, Map<String, Long>> {
        val history = mutableListOf<HistoryEntry>()
        obj.optJSONArray("history")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val drama = o.optJSONObject("drama")?.let { store.dramaFromPublic(it) }
                    ?: continue
                if (drama.id.isEmpty()) continue
                history.add(
                    HistoryEntry(
                        drama, o.optInt("episode", 1),
                        o.optLong("position"), o.optLong("updated")
                    )
                )
            }
        }
        val follows = mutableListOf<Pair<Drama, Long>>()
        obj.optJSONArray("follows")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val drama = o.optJSONObject("drama")?.let { store.dramaFromPublic(it) }
                    ?: continue
                if (drama.id.isEmpty()) continue
                follows.add(drama to o.optLong("t"))
            }
        }
        val tomb = mutableMapOf<String, Long>()
        obj.optJSONObject("followTomb")?.let { t ->
            t.keys().forEach { k -> tomb[k] = t.optLong(k) }
        }
        return Triple(history, follows, tomb)
    }

    /** 本地与远端合并，返回 (合并后 JSON, 历史, 追更, 墓碑)。合并规则见 PureSync。 */
    private fun mergeAll(
        store: Store,
        remote: Triple<List<HistoryEntry>, List<Pair<Drama, Long>>, Map<String, Long>>
    ): Triple<List<HistoryEntry>, List<Pair<Drama, Long>>, Map<String, Long>> {
        val (history, follows, tomb) = remote
        val localHist = store.history()
        val mergedHistIds = PureSync.mergeHistory(
            localHist.map { PureSync.Hist(it.drama.id, it.episodeIndex, it.positionMs, it.updatedAt) },
            history.map { PureSync.Hist(it.drama.id, it.episodeIndex, it.positionMs, it.updatedAt) }
        )
        val byId = (localHist + history).associateBy { it.drama.id }
        val finalHistory = mergedHistIds.mapNotNull { h ->
            byId[h.id]?.copy(episodeIndex = h.episode, positionMs = h.position, updatedAt = h.updated)
        }
        val localMeta = store.followMeta()
        val (mergedFol, mergedTomb) = PureSync.mergeFollows(
            store.follows().map { PureSync.Fol(it.id, localMeta[it.id]?.first ?: 0L) },
            follows.map { PureSync.Fol(it.first.id, it.second) },
            store.followTomb(), tomb
        )
        val dramaById = (store.follows() + follows.map { it.first }).associateBy { it.id }
        val finalFollows = mergedFol.mapNotNull { f -> dramaById[f.id]?.let { it to f.t } }
        return Triple(finalHistory, finalFollows, mergedTomb)
    }

    private fun mergedJson(
        store: Store,
        merged: Triple<List<HistoryEntry>, List<Pair<Drama, Long>>, Map<String, Long>>
    ): JSONObject = JSONObject()
        .put("history", JSONArray(merged.first.map {
            JSONObject().put("drama", store.dramaJsonPublic(it.drama))
                .put("episode", it.episodeIndex)
                .put("position", it.positionMs)
                .put("updated", it.updatedAt)
        }))
        .put("follows", JSONArray(merged.second.map {
            JSONObject().put("drama", store.dramaJsonPublic(it.first)).put("t", it.second)
        }))
        .put("followTomb", JSONObject().apply {
            merged.third.forEach { (id, t) -> put(id, t) }
        })

    /**
     * 同步一轮：取云端密文→本机解密→与本地合并→加密→带版本号写回（冲突重试重合并）。
     * 解不开绝不覆盖云端。未登录/旧版登录态返回提示。后台线程调用，返回人话结果。
     */
    fun syncNow(store: Store): String {
        val token = store.syncToken
        if (token.isEmpty()) return "还没登录轻账号"
        val user = store.syncUser
        val encKey = runCatching {
            java.util.Base64.getDecoder().decode(store.syncEncKey)
        }.getOrNull()
        if (user.isEmpty() || encKey == null || encKey.size != 32) {
            // v0.1.26 明文版登录态没有加密钥：清掉，要求按加密版重新注册登录
            store.syncToken = ""
            store.syncEncKey = ""
            return "同步已升级端到端加密，请在「我的」重新注册登录（旧账号需重新注册，本机记录保留）"
        }
        repeat(3) {
            val (gCode, gObj) = post(
                "/blob",
                JSONObject().put("token", token).put("product", PureSync.PRODUCT)
            )
            if (gCode == 401) {
                store.syncToken = ""
                store.syncEncKey = ""
                return "登录已过期，在「我的」重新登录"
            }
            if (gCode != 200 || gObj == null || !gObj.optBoolean("ok")) {
                return errOf(gCode, gObj, "同步失败，稍后再试")
            }
            val rev = gObj.optLong("rev")
            val blob = gObj.optJSONObject("blob")
            val remote = if (blob == null) {
                Triple(emptyList(), emptyList(), emptyMap())
            } else {
                val plain = PureSync.decrypt(
                    encKey, user, blob.optString("iv"), blob.optString("ct")
                ) ?: return "云端密文解不开（密码不对或数据损坏），本机记录保留，未覆盖云端"
                val obj = runCatching { JSONObject(plain) }.getOrNull()
                    ?: return "云端密文解不开（数据损坏），本机记录保留，未覆盖云端"
                parseRemote(store, obj)
            }
            val merged = mergeAll(store, remote)
            val (iv, ct) = PureSync.encrypt(encKey, user, mergedJson(store, merged).toString())
            val (pCode, pObj) = post(
                "/blob/put",
                JSONObject().put("token", token).put("product", PureSync.PRODUCT)
                    .put("expectedRev", rev).put("iv", iv).put("ct", ct)
            )
            if (pCode == 409) return@repeat // 别台刚写过：重新取密文再合并
            if (pCode == 401) {
                store.syncToken = ""
                store.syncEncKey = ""
                return "登录已过期，在「我的」重新登录"
            }
            if (pCode != 200 || pObj == null || !pObj.optBoolean("ok")) {
                return errOf(pCode, pObj, "同步失败，稍后再试")
            }
            // 落盘前再与本地合并一次：同步期间本机新看的进度不能被整表覆盖
            val finalMerged = mergeAll(store, merged)
            store.applySync(finalMerged.first, finalMerged.second, finalMerged.third)
            store.syncLastAt = System.currentTimeMillis()
            DiagLog.log(
                "同步",
                "完成（密文）历史${finalMerged.first.size} 追更${finalMerged.second.size}"
            )
            return "已同步：历史 ${finalMerged.first.size} 部 · 追更 ${finalMerged.second.size} 部"
        }
        return "同步冲突多次，稍后再试"
    }
}
