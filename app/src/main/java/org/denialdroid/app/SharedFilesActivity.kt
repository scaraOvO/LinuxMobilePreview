package org.denialdroid.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.*
import java.nio.file.Path
import java.text.DateFormat
import java.util.Date

/** A real manager for the directory mounted into Linux (no broad storage permission). */
class SharedFilesActivity : Activity() {
    private lateinit var base: Path
    private lateinit var files: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var breadcrumb: LinearLayout
    private lateinit var status: TextView
    private lateinit var count: TextView
    private lateinit var importButton: Button
    private lateinit var mkdirButton: Button
    private lateinit var refreshButton: Button
    private var location: List<String> = emptyList()
    private var pendingLocation: List<String> = emptyList()
    private var selected: String? = null
    private var busy = false
    private var listingGeneration = 0
    private val importCode = 501
    private val exportCode = 502

    private fun dp(v: Int) = M3Ui.dp(this, v)
    private fun label(value: String, size: Float, secondary: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(if(secondary) M3Ui.secondary else M3Ui.onSurface)
    }
    private fun button(title: String, filled: Boolean = false, compact: Boolean = true, action: () -> Unit) =
        Button(this).apply {
            text = title; M3Ui.button(this, filled, compact)
            setOnClickListener { if(!busy) action() }
        }
    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
    }
    private fun spaced(height: Int = -2, top: Int = 8) =
        LinearLayout.LayoutParams(-1, if(height < 0) height else dp(height)).apply { topMargin = dp(top) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        base = RootfsManager(this).base.toPath()
        location = state?.getStringArrayList("location")?.toList().orEmpty()
        pendingLocation = state?.getStringArrayList("pendingLocation")?.toList() ?: location
        selected = state?.getString("selected")
        window.statusBarColor = M3Ui.surface
        window.navigationBarColor = M3Ui.surface
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(M3Ui.surface)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = row()
        header.addView(button("‹") { goBack() }.apply { contentDescription = "返回上一级" },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("文件管理器", 24f).apply { M3Ui.title(this, 24f) })
            addView(label("Android 与 Linux 共享空间", 13f, true))
        }
        header.addView(titles, LinearLayout.LayoutParams(0,-2,1f))
        page.addView(header)

        val pathCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = M3Ui.shape(this@SharedFilesActivity, M3Ui.container, 20)
            setPadding(dp(14),dp(10),dp(14),dp(10))
            addView(label("当前位置", 12f, true))
        }
        breadcrumb = row()
        pathCard.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(breadcrumb)
        })
        count = label("", 12f, true)
        pathCard.addView(count)
        page.addView(pathCard, spaced(top = 16))

        val actions = row()
        importButton = button("导入文件", filled = true) {
            pendingLocation = location
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }, importCode)
        }
        mkdirButton = button("新建目录") { promptName("新建目录", "", "创建") { value ->
            val target = location
            operation("正在创建目录…") { SharedFiles.createFolder(base, target, value); "已创建 $value" }
        } }
        refreshButton = button("刷新") { refresh() }
        for((index, control) in listOf(importButton, mkdirButton, refreshButton).withIndex()) {
            actions.addView(control, LinearLayout.LayoutParams(0,dp(46), if(index == 2) .8f else 1f).apply {
                if(index > 0) marginStart = dp(8)
            })
        }
        page.addView(actions, spaced(top = 12))
        status = label("", 13f, true).apply {
            setPadding(dp(4),dp(2),dp(4),dp(2)); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            maxLines = 4; ellipsize = TextUtils.TruncateAt.END
        }
        page.addView(status, spaced(top = 6))

        files = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,0,0,dp(8)) }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(files) }
        page.addView(scroll, LinearLayout.LayoutParams(-1,0,1f).apply { topMargin = dp(4) })
        page.addView(label("文件仅保存在 ${SharedFiles.guestPath}，导入或导出使用系统文件选择器。",12f,true),
            spaced(top = 6))
        setContentView(page)
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("location", ArrayList(location))
        outState.putStringArrayList("pendingLocation", ArrayList(pendingLocation))
        outState.putString("selected", selected)
    }
    override fun onResume() { super.onResume(); if(::files.isInitialized && !busy) refresh() }
    @Deprecated("Platform back support")
    override fun onBackPressed() { goBack() }

    private fun goBack() {
        if(busy) { Toast.makeText(this, "请等待文件操作完成", Toast.LENGTH_SHORT).show(); return }
        if(location.isEmpty()) finish() else navigate(location.dropLast(1))
    }
    private fun navigate(path: List<String>) {
        if(busy) return
        location = path
        status.text = ""
        files.removeAllViews()
        scroll.scrollTo(0,0)
        refresh()
    }
    private fun showBreadcrumb() {
        breadcrumb.removeAllViews()
        fun part(title: String, depth: Int) {
            breadcrumb.addView(button(title, filled = depth == location.size) {
                navigate(location.take(depth))
            }.apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(240)
                contentDescription = if(depth == 0) "共享目录根目录" else title
            }, LinearLayout.LayoutParams(-2,dp(40)))
        }
        part("共享目录",0)
        location.forEachIndexed { index, dir ->
            breadcrumb.addView(label(" / ",14f,true))
            part(dir,index+1)
        }
        (breadcrumb.parent as? HorizontalScrollView)?.post {
            (breadcrumb.parent as? HorizontalScrollView)?.fullScroll(View.FOCUS_RIGHT)
        }
    }
    private fun formatSize(bytes: Long): String = android.text.format.Formatter.formatFileSize(this, bytes)
    private fun formatDate(ms: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

    private fun refresh() {
        if(!::files.isInitialized || busy || isDestroyed) return
        showBreadcrumb()
        val current = location.toList()
        val generation = ++listingGeneration
        count.text = "正在读取…"
        Thread {
            val result = runCatching { SharedFiles.entries(base, current) }
            runOnUiThread {
                if(isDestroyed || isFinishing || generation != listingGeneration || current != location || busy) return@runOnUiThread
                result.onSuccess { entries ->
                    files.removeAllViews()
                    val folders = entries.count { it.directory }
                    count.text = "$folders 个目录 · ${entries.size-folders} 个文件"
                    if(entries.isEmpty()) {
                        files.addView(LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                            background = M3Ui.shape(this@SharedFilesActivity,M3Ui.container,24)
                            setPadding(dp(20),dp(26),dp(20),dp(26))
                            addView(label("此目录为空",18f).apply { gravity = Gravity.CENTER })
                            addView(label("导入 Android 文件，或在 Linux 中把文件复制到此目录。",13f,true).apply {
                                gravity = Gravity.CENTER; setPadding(0,dp(8),0,dp(6))
                            })
                        }, spaced(top=12))
                    } else { entries.forEach { files.addView(entryRow(it),spaced(top=6)) } }
                }.onFailure {
                    files.removeAllViews()
                    count.text = "无法读取目录"
                    status.text = "读取失败：${it.message ?: it.javaClass.simpleName}"
                    if(location.isNotEmpty()) files.addView(button("回到共享目录"){navigate(emptyList())},spaced(top=12))
                }
            }
        }.start()
    }

    private fun entryRow(entry: SharedFiles.Entry): View = row().apply {
        background = M3Ui.shape(this@SharedFilesActivity, M3Ui.container, 16)
        setPadding(dp(11),dp(8),dp(7),dp(8))
        val icon = label(if(entry.directory) "DIR" else "FILE",11f).apply {
            gravity = Gravity.CENTER
            setTextColor(M3Ui.onPrimaryContainer)
            background = M3Ui.shape(this@SharedFilesActivity,M3Ui.primaryContainer,12)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        addView(icon, LinearLayout.LayoutParams(dp(45),dp(45)).apply { marginEnd=dp(12) })
        val details = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(entry.name,16f).apply { maxLines=2; ellipsize=TextUtils.TruncateAt.END })
            val type = if(entry.directory) "文件夹" else formatSize(entry.size)
            addView(label("$type · ${formatDate(entry.modified)}",11f,true).apply {
                maxLines = 1; ellipsize=TextUtils.TruncateAt.END
            })
        }
        addView(details,LinearLayout.LayoutParams(0,-2,1f))
        addView(button(if(entry.directory) "›" else "⋯") { menu(entry) }.apply {
            contentDescription = "管理 ${entry.name}"
        },LinearLayout.LayoutParams(dp(43),dp(43)).apply { marginStart=dp(8) })
        isClickable = true; isFocusable = true
        setOnClickListener {
            if(!busy) { if(entry.directory) navigate(location + entry.name) else menu(entry) }
        }
        setOnLongClickListener { if(!busy) menu(entry); true }
    }

    private fun menu(entry: SharedFiles.Entry) {
        if(busy) return
        val items = if(entry.directory) arrayOf("打开目录","重命名","删除空目录") else arrayOf("导出至 Android","重命名","删除")
        AlertDialog.Builder(this).setTitle(entry.name).setItems(items) { _, which ->
            when(which) {
                0 -> if(entry.directory) navigate(location + entry.name) else requestExport(entry.name)
                1 -> promptName("重命名",entry.name,"保存") { value ->
                    val target = location
                    operation("正在重命名…") { SharedFiles.rename(base,target,entry.name,value); "已重命名为 $value" }
                }
                2 -> AlertDialog.Builder(this).setTitle("确认删除？")
                    .setMessage(if(entry.directory) "仅可删除空目录：${entry.name}。不会递归删除目录内容。"
                        else "将从 Linux 共享目录中永久删除 ${entry.name}。")
                    .setNegativeButton("取消",null).setPositiveButton("删除") { _, _ ->
                        val target=location
                        operation("正在删除…") { SharedFiles.delete(base,target,entry.name); "已删除 ${entry.name}" }
                    }.show()
            }
        }.setNegativeButton("取消",null).show()
    }

    private fun promptName(title: String, initial: String, actionName: String, action: (String)->Unit) {
        val editor = EditText(this).apply { setSingleLine(); setText(initial); hint="名称"; selectAll() }
        val wrap = LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(24),dp(8),dp(24),0); addView(editor)
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(wrap)
            .setNegativeButton("取消",null).setPositiveButton(actionName,null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name=editor.text.toString().trim()
                if(name.isBlank() || name.startsWith(".") || name.contains('/') || name.contains('\\') ||
                    name.any { Character.isISOControl(it) } || name.toByteArray(Charsets.UTF_8).size > 255) {
                    editor.error="请输入有效名称（不可包含路径分隔符或以 . 开头）"
                } else { dialog.dismiss(); action(name) }
            }
        }
        dialog.show()
    }
    private fun requestExport(file: String) {
        pendingLocation = location
        selected = file
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type=mime; putExtra(Intent.EXTRA_TITLE,file)
        }, exportCode)
    }

    private fun operation(start: String, work: () -> String) {
        if(busy) return
        busy=true; ++listingGeneration; status.text=start
        for(button in listOf(importButton,mkdirButton,refreshButton)) button.isEnabled=false
        Thread {
            val message=try { work() } catch(e:Exception) {
                "操作失败：${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                busy=false
                if(!isDestroyed && !isFinishing) {
                    for(button in listOf(importButton,mkdirButton,refreshButton)) button.isEnabled=true
                    status.text=message; refresh()
                }
            }
        }.start()
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) else null
        }

    @Deprecated("Storage Access Framework result")
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode != importCode && requestCode != exportCode || resultCode != RESULT_OK || data == null || busy) return
        val target=pendingLocation.toList()
        if(requestCode == importCode) {
            val sources=linkedSetOf<Uri>()
            data.data?.let { sources.add(it) }
            data.clipData?.let { clip -> for(i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { sources.add(it) } }
            if(sources.isEmpty()) return
            operation("正在导入 ${sources.size} 个文件…") {
                val failures=ArrayList<String>()
                val saved=ArrayList<String>()
                for(uri in sources) {
                    try {
                        val raw=displayName(uri)
                        val filename=contentResolver.openInputStream(uri)?.use { SharedFiles.importFile(base,target,raw,it) }
                            ?: error("无法读取文件")
                        saved.add(filename)
                    } catch(e:Exception) { failures.add(e.message ?: e.javaClass.simpleName) }
                }
                if(failures.isEmpty()) "已导入 ${saved.size} 个文件：${saved.joinToString("、")}"
                else "已导入 ${saved.size} 个文件，${failures.size} 个失败：${failures.first()}"
            }
        } else {
            val uri = data.data ?: return
            val exporting = selected ?: return
            operation("正在导出 $exporting…") {
                contentResolver.openOutputStream(uri,"w")?.use { SharedFiles.exportFile(base,target,exporting,it) }
                    ?: error("无法写入目标")
                "已导出 $exporting"
            }
        }
    }
}
