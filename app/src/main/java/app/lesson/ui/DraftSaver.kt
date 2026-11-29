package app.lesson.ui

import android.app.Application
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Note bodies remain in a ViewModel across rotation; the Bundle contains only a random token. */
data class NoteDraftState(
    val text:String = "",
    val loading:Boolean = true,
    val problem:Boolean = false,
    val revision:Long = 0,
    val persistedRevision:Long = -1,
)

/**
 * File reads, writes and fsync are exclusively IO work. Autosave is debounced by 300ms. A sudden
 * process termination can lose input since the last completed autosave; normal rotation uses
 * the up-to-date memory cache. Explicit Save still awaits the real Room write in the editor.
 */
class NoteDraftViewModel(application:Application):AndroidViewModel(application) {
    private class Entry(initial:String) {
        val state=MutableStateFlow(NoteDraftState(text=initial))
        val mutex=Mutex()
        var write:Job?=null
    }
    private val entries=mutableMapOf<String,Entry>()
    private val directory=File(application.noBackupFilesDir,"editor-drafts")
    private fun file(token:String):File {
        require(token.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        return File(directory,"$token.txt")
    }
    fun open(token:String,initial:String):StateFlow<NoteDraftState> {
        entries[token]?.let{return it.state}
        val entry=Entry(initial)
        entries[token]=entry
        viewModelScope.launch {
            try {
                val restored=withContext(Dispatchers.IO){
                    val source=file(token)
                    val atomic=AtomicFile(source)
                    if(source.isFile||File(source.path+".bak").isFile) atomic.openRead().use{input->
                        val buffer=ByteArray(8192);val output=java.io.ByteArrayOutputStream();var total=0
                        while(true){val count=input.read(buffer);if(count<0)break;total+=count;require(total<=800000);output.write(buffer,0,count)}
                        output.toString("UTF-8").also{require(it.length<=200000)}
                    }else initial
                }
                entry.state.update{it.copy(text=restored,loading=false)}
            }catch(e:Exception){if(e is CancellationException)throw e;entry.state.update{it.copy(loading=false,problem=true)}}
        }
        return entry.state
    }
    fun update(token:String,text:String) {
        require(text.length<=200000)
        val entry=entries[token]?:return
        if(entry.state.value.loading)return
        entry.state.update{it.copy(text=text,revision=it.revision+1)}
        entry.write?.cancel()
        entry.write=viewModelScope.launch {
            delay(300)
            val snapshot=entry.state.value
            try {
                withContext(Dispatchers.IO){entry.mutex.withLock{
                    directory.mkdirs()
                    val atomic=AtomicFile(file(token));var output:java.io.FileOutputStream?=null
                    try {
                        output=atomic.startWrite();output.write(snapshot.text.toByteArray(Charsets.UTF_8));output.fd.sync()
                        atomic.finishWrite(output)
                        // finishWrite can log a rename failure; verify the persisted bytes before
                        // telling the user their draft is protected.
                        require(file(token).isFile&&file(token).readText(Charsets.UTF_8)==snapshot.text)
                    }catch(e:Exception){output?.let{atomic.failWrite(it)};throw e}
                }}
                entry.state.update{it.copy(persistedRevision=snapshot.revision,problem=false)}
            }catch(e:Exception){if(e is CancellationException)throw e;entry.state.update{it.copy(problem=true)}}
        }
    }
    fun discard(token:String) {
        val entry=entries.remove(token)?:return
        entry.write?.cancel()
        viewModelScope.launch(Dispatchers.IO){entry.mutex.withLock{AtomicFile(file(token)).delete()}}
    }
}
