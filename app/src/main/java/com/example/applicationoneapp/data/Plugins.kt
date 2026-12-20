package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

/**
 * 已安装插件集合 + 插件展示目录。
 *
 * 两类插件：
 *  1. 内置插件（[BUILTIN]）：功能是打包进 APK 的原生 Activity（门锁 / 地图 / 取件码…）。
 *  2. 远程网页插件：manifest.json 里声明，功能 HTML 下载到 filesDir，由 WebPluginActivity 打开。
 *     [registerRemote] 把它的展示信息持久化，重启后首页仍能认出它。
 *
 * 插件库点「获取」走 JS Bridge：内置项只写 id；网页项先 [PluginRepo.download] 再落到这里。
 * 首页「工具启动」按 [installed] 渲染入口卡片，点击由 MainActivity.openItem 路由。
 */
object Plugins {

    private const val SP = "plugins"
    private const val KEY_INSTALLED = "installed"
    private const val KEY_REMOTE = "remote_catalog"

    // 这六个 id 现在只作为「在线插件仓库的网页启动器」标识：
    // 功能仍在 APK 里（原生 Activity），但入口必须从线上下载，未获取前不可用。
    const val ID_LOCK = "lock"            // 智能门锁（网页启动器 → SmartLockActivity）
    const val ID_MAP = "map"              // 实景地图（网页启动器 → CampusMapActivity）
    const val ID_PICKUP = "pickup"        // 多多取件码（网页启动器 → PickupCodeActivity）
    const val ID_TAOBAO_PICKUP = "taobao_pickup" // 淘宝取件码（网页启动器 → TaobaoPickupCodeActivity）
    const val ID_DEVTEST = "devtest"      // 开发者测试（网页启动器 → DevTestActivity）
    const val ID_GRADES = "grades"        // 成绩单（网页启动器 → GradesActivity）
    const val ID_HOMEWORK = "homework"    // 学习通作业（网页启动器 → HomeworkActivity）
    const val ID_VIRTUALLOCATION = "virtuallocation" // 虚拟定位（网页启动器 → VirtualLocationActivity）
    /** 内置插件：资料库（app 内原生页面，随 app 提供，不走远端插件仓库） */
    const val ID_LIBRARY = "library"

    /** 已从在线仓库下架的插件：老用户 SP 里可能还留着，syncRemote / purgeRemoved 时清掉 */
    private val REMOVED_IDS = setOf("notes", "countdown", "timetable")

    data class Plugin(
        val id: String,
        val name: String,
        val desc: String,
        val icon: String,
        val tone: String = "ink",
        val remote: Boolean = false,
    )

    /**
     * 内置插件目录：随 app 提供，始终视为已安装，不可卸载。
     *
     * 之前打包进 APK 的原生功能（门锁 / 地图 / 取件码 / 成绩 / 学习通作业 / 开发者测试）
     * 已统一改成「在线插件仓库的网页启动器」：入口与说明从线上 manifest 下载到
     * filesDir，用户从插件库「获取」后才登记到 [remoteCatalog] 并出现在首页。
     * 没有下载过入口 HTML 时，这几个 id 不在任何目录里，首页不会出现、也不会被路由。
     * ID_* 常量保留只作 id / 白名单标识，不再代表「可本地直接安装的内置插件」。
     *
     * 唯一常驻内置的是资料库（[ID_LIBRARY]）：功能全在 APK 内，对应鸿蒙 Plugins.BUILTINS。
     */
    val BUILTIN: Map<String, Plugin> = mapOf(
        ID_LIBRARY to Plugin(
            id = ID_LIBRARY,
            name = "资料库",
            desc = "十二大学科门类 · 同学共享资料",
            icon = "library",
            tone = "sage",
            remote = false,
        ),
    )

    /** 兼容旧引用 */
    val CATALOG: Map<String, Plugin> get() = BUILTIN

    /** 远程网页插件的展示信息缓存（进程内），由 [syncRemote] 从 SP 回填 */
    private val remoteCatalog = java.util.Collections.synchronizedMap(LinkedHashMap<String, Plugin>())

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** 从 SP 读回远程插件展示信息（每次渲染前调，重启后也能认出已装的网页插件） */
    fun syncRemote(ctx: Context) {
        purgeRemoved(ctx)
        val raw = sp(ctx).getString(KEY_REMOTE, null) ?: return
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            val seen = HashSet<String>()
            while (keys.hasNext()) {
                val id = keys.next()
                if (id in REMOVED_IDS) continue
                val o = root.optJSONObject(id) ?: continue
                seen.add(id)
                remoteCatalog[id] = Plugin(
                    id = id,
                    name = o.optString("name", id),
                    desc = o.optString("desc"),
                    icon = o.optString("icon", "package"),
                    tone = o.optString("tone", "ink"),
                    remote = true,
                )
            }
            (remoteCatalog.keys.toSet() - seen).forEach { remoteCatalog.remove(it) }
        } catch (_: Exception) {
        }
    }

    /**
     * 清掉已下架插件在老用户本机的残留：下载文件 + 展示信息 + 已装列表。
     * 按 id 记录已清理集合，后续再下架新插件只补清新增的那个，不会漏也不会重复做文件 IO。
     */
    private fun purgeRemoved(ctx: Context) {
        val store = sp(ctx)
        val key = "purged_removed_ids"
        val done = store.getString(key, null).orEmpty()
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val todo = REMOVED_IDS - done
        if (todo.isEmpty()) return
        for (id in todo) {
            PluginRepo.remove(ctx, id)
            remoteCatalog.remove(id)
        }
        // 从 remote_catalog 与 installed 两个 JSON/CSV 里剔掉下架 id
        val root = JSONObject(store.getString(KEY_REMOTE, null).orEmpty().ifBlank { "{}" })
        for (id in todo) root.remove(id)
        val saved = store.getString(KEY_INSTALLED, null).orEmpty()
        val kept = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() && it !in REMOVED_IDS }
        store.edit(commit = true) {
            putString(KEY_REMOTE, root.toString())
            putString(KEY_INSTALLED, kept.joinToString(","))
            putString(key, (done + todo).joinToString(","))
        }
    }

    /** 插件库下载网页插件后登记展示信息 */
    fun registerRemote(ctx: Context, meta: PluginRepo.PluginMeta) {
        remoteCatalog[meta.id] = Plugin(
            id = meta.id,
            name = meta.name,
            desc = meta.desc,
            icon = meta.icon,
            tone = meta.tone,
            remote = true,
        )
        val root = JSONObject()
        for ((id, p) in remoteCatalog) {
            if (!p.remote) continue
            root.put(id, JSONObject().apply {
                put("name", p.name); put("desc", p.desc); put("icon", p.icon); put("tone", p.tone)
            })
        }
        sp(ctx).edit(commit = true) { putString(KEY_REMOTE, root.toString()) }
    }

    /** 是否远程网页插件（决定走 WebPluginActivity 还是原生路由）；内置插件固定为 false */
    fun isRemote(ctx: Context, id: String): Boolean {
        if (BUILTIN.containsKey(id)) return false
        syncRemote(ctx)
        return remoteCatalog[id]?.remote == true
    }

    /** 内置 + 远程的完整目录 */
    fun catalog(ctx: Context): Map<String, Plugin> {
        syncRemote(ctx)
        return BUILTIN + remoteCatalog
    }

    /** 只按 id 取名字（无 Context 的兜底路径，如 HomeGroups.title） */
    fun nameOf(id: String): String = BUILTIN[id]?.name ?: remoteCatalog[id]?.name ?: id

    /** 已安装的插件 id：内置插件在前，其后为已获取的远程插件（过滤掉目录里不存在的旧数据） */
    fun installed(ctx: Context): List<String> {
        val all = catalog(ctx)
        val out = BUILTIN.keys.toMutableList()
        val saved = sp(ctx).getString(KEY_INSTALLED, null) ?: return out
        val ids = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        ids.forEach { if (it in all && it !in out) out.add(it) }
        return out
    }

    fun isInstalled(ctx: Context, id: String): Boolean = id in installed(ctx)

    fun install(ctx: Context, id: String) {
        val all = catalog(ctx)
        if (id !in all && PluginRepo.installedVersion(ctx, id) == 0) return
        val cur = installed(ctx).toMutableList()
        if (id !in cur) cur.add(id)
        sp(ctx).edit(commit = true) { putString(KEY_INSTALLED, cur.joinToString(",")) }
    }

    fun uninstall(ctx: Context, id: String) {
        if (BUILTIN.containsKey(id)) return
        val cur = installed(ctx).filter { it != id }
        sp(ctx).edit(commit = true) { putString(KEY_INSTALLED, cur.joinToString(",")) }
        remoteCatalog.remove(id)
        val root = JSONObject()
        for ((rid, p) in remoteCatalog) {
            if (!p.remote) continue
            root.put(rid, JSONObject().apply {
                put("name", p.name); put("desc", p.desc); put("icon", p.icon); put("tone", p.tone)
            })
        }
        sp(ctx).edit(commit = true) { putString(KEY_REMOTE, root.toString()) }
        PluginRepo.remove(ctx, id)
    }
}
