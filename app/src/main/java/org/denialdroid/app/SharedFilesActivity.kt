package org.denialdroid.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.*
import java.nio.file.Path

class SharedFilesActivity: Activity() {
    private lateinit var base:Path
    private lateinit var files:LinearLayout
    private lateinit var status:TextView
    private var selected:String?=null
    private var busy=false
    private val importCode=501
    private val exportCode=502
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        base=RootfsManager(this).base.toPath()
        selected=state?.getString("selected")
        val page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(M3Ui.surface);val pad=M3Ui.dp(this@SharedFilesActivity,16);setPadding(pad,pad,pad,pad)}
        fun button(title:String,action:()->Unit)=Button(this).apply{
            text=title;M3Ui.button(this);setOnClickListener{if(!busy)action()}
        }
        page.addView(TextView(this).apply{text="Android ↔ Linux 文件交换";M3Ui.title(this,24f)})
        page.addView(TextView(this).apply{text="Linux 路径：${SharedFiles.guestPath}\n只交换你主动选择的文件，不需要访问全部 Android 存储。"})
        status=TextView(this)
        page.addView(status)
        page.addView(button("导入 Android 文件"){
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{
                addCategory(Intent.CATEGORY_OPENABLE);type="*/*"
            },importCode)
        })
        page.addView(button("刷新"){refresh()})
        files=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        page.addView(ScrollView(this).apply{addView(files)},LinearLayout.LayoutParams(-1,0,1f))
        page.addView(button("返回"){finish()})
        setContentView(page)
        refresh()
    }
    override fun onSaveInstanceState(outState:Bundle){super.onSaveInstanceState(outState);outState.putString("selected",selected)}
    override fun onResume(){super.onResume();if(::files.isInitialized&&!busy)refresh()}
    private fun refresh(){
        files.removeAllViews()
        try{
            val names=SharedFiles.list(base)
            if(names.isEmpty())files.addView(TextView(this).apply{text="暂无文件。导入 Android 文件，或在 Linux 中将文件复制到共享目录。"})
            names.forEach { file ->
                files.addView(Button(this).apply{
                    text="导出：$file";M3Ui.button(this);setOnClickListener{
                        if(!busy){
                            selected=file
                            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                                addCategory(Intent.CATEGORY_OPENABLE);type="application/octet-stream";putExtra(Intent.EXTRA_TITLE,file)
                            },exportCode)
                        }
                    }
                })
            }
        }catch(e:Exception){status.text="读取共享目录失败：${e.message}"}
    }
    @Deprecated("Storage Access Framework result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=importCode&&requestCode!=exportCode)return
        val uri=data?.data ?: return
        if(resultCode!=RESULT_OK||busy)return
        val exporting=selected
        busy=true;status.text="正在传输…"
        Thread{
            val message=try{
                if(requestCode==importCode){
                    val raw=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{
                        if(it.moveToFirst())it.getString(0) else null
                    }
                    val saved=contentResolver.openInputStream(uri)?.use{SharedFiles.importFile(base,raw,it)}
                        ?:error("无法读取文件")
                    "已导入 ${SharedFiles.guestPath}/$saved"
                }else{
                    requireNotNull(exporting){"未选择文件"}
                    contentResolver.openOutputStream(uri,"w")?.use{SharedFiles.exportFile(base,exporting,it)}
                        ?:error("无法写入目标")
                    "已导出 $exporting"
                }
            }catch(e:Exception){"文件传输失败：${e.message}"}
            runOnUiThread{busy=false;if(!isDestroyed){status.text=message;refresh()}}
        }.start()
    }
}
