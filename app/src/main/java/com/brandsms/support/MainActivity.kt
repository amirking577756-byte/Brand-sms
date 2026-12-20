package com.brandsms.support

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.os.Environment
import android.widget.Toast
import android.media.RingtoneManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

private val Navy = Color(0xFF10213F); private val Blue = Color(0xFF1967F2); private val Mint = Color(0xFF22C7A2); private val Bg = Color(0xFFF4F7FB)
data class Session(val token:String,val name:String,val role:String)
data class Msg(val id:Long,val mine:Boolean,val text:String,val time:Long,val status:String="sent",val reaction:String="",val fileName:String?=null,val fileMime:String?=null,val fileUrl:String?=null)
data class AdminUser(val id:Int,val name:String,val username:String)
data class Thread(val id:Int,val name:String,val preview:String,val unread:Int)
data class BroadcastMessage(val id:Long,val text:String,val time:Long)

private fun displayName(c: Context, uri: Uri): String {
    c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
        if (cur.moveToFirst()) return cur.getString(0) ?: "Shared file"
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "Shared file"
}

private object MimeTypes {
    fun fromName(name:String):String = when(name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt" -> "text/plain"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        else -> ""
    }
}

class MainActivity:ComponentActivity(){ override fun onCreate(b:Bundle?){super.onCreate(b);WindowCompat.setDecorFitsSystemWindows(window,false);if(Build.VERSION.SDK_INT>=33)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),42);setContent{BrandApp()}} }

class AppVm:ViewModel(){
	 private val http=OkHttpClient(); private val base=BuildConfig.BASE_URL.trimEnd('/')
	 private var appContext:Context?=null
	 fun attachContext(c:Context){appContext=c.applicationContext;val nm=appContext!!.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager;if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel("messages","Messages",NotificationManager.IMPORTANCE_HIGH).apply{setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),null)})}
	 private fun alert(incoming:Boolean){val c=appContext?:return;try{RingtoneManager.getRingtone(c,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)).play()}catch(_:Exception){};if(incoming)try{val n=NotificationCompat.Builder(c,"messages").setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("Brand SMS Support").setContentText("New support message").setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build();(c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(77,n)}catch(_:SecurityException){}}
	 private suspend fun fetchAttachment(c:Context,m:Msg):Pair<File,String>? = withContext(Dispatchers.IO){
		 val s=session?:return@withContext null; val url=m.fileUrl?.takeIf{it.isNotBlank()} ?: return@withContext null
		 try {
			 val r=http.newCall(Request.Builder().url(base+url).header("Authorization","Bearer ${s.token}").build()).execute()
			 if(!r.isSuccessful) return@withContext null
			 val original=(m.fileName ?: "shared_file").replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "shared_file" }
			 val out=File.createTempFile("attachment_${m.id}_", "_${original}", c.cacheDir)
			r.body?.byteStream()?.use{input->FileOutputStream(out).use{output->input.copyTo(output)}} ?: return@withContext null
			 val inferred=MimeTypes.fromName(original)
			 val mime=if(inferred.isNotBlank()) inferred else (m.fileMime?.takeIf{it.isNotBlank()} ?: "*/*")
			 Pair(out,mime)
		 } catch(_:Exception) { null }
	 }

	 fun downloadAttachment(c:Context,m:Msg)=viewModelScope.launch{
		 val original=(m.fileName ?: "shared_file").replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "shared_file" }
		 val result=fetchAttachment(c,m)
		 if(result==null){Toast.makeText(c,"File download failed",Toast.LENGTH_LONG).show();return@launch}
		 val (temp,mime)=result
		 try {
			 if(Build.VERSION.SDK_INT>=29){
				 val values=ContentValues().apply{put(MediaStore.Downloads.DISPLAY_NAME,original);put(MediaStore.Downloads.MIME_TYPE,mime);put(MediaStore.Downloads.IS_PENDING,1)}
				 val uri=c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values) ?: throw IllegalStateException()
				c.contentResolver.openOutputStream(uri)?.use{out->temp.inputStream().use{it.copyTo(out)}} ?: throw IllegalStateException()
				values.clear();values.put(MediaStore.Downloads.IS_PENDING,0);c.contentResolver.update(uri,values,null,null)
			 } else {
				 val dir=c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: c.cacheDir; temp.copyTo(File(dir,original),true)
			 }
			 Toast.makeText(c,"File downloaded: $original",Toast.LENGTH_LONG).show()
		 } catch(_:Exception){Toast.makeText(c,"File download failed",Toast.LENGTH_LONG).show()} finally {temp.delete()}
	 }

	 fun openAttachment(c:Context,m:Msg)=viewModelScope.launch{
		 val original=(m.fileName ?: "shared_file").replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "shared_file" }
		 val result=fetchAttachment(c,m)
		 if(result==null){Toast.makeText(c,"File could not be downloaded",Toast.LENGTH_LONG).show();return@launch}
		 val (temp,mime)=result
		 try {
			 val uri=FileProvider.getUriForFile(c,"com.brandsms.support.fileprovider",temp)
			 val view=Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
			 view.clipData=ClipData.newRawUri("shared_file",uri)
			 try { c.startActivity(Intent.createChooser(view,"Open with").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
			 catch(_:ActivityNotFoundException) {
				 val share=Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
				 share.clipData=ClipData.newRawUri("shared_file",uri)
				 c.startActivity(Intent.createChooser(share,"Open or share with").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
			 }
		 } catch(_:Exception){Toast.makeText(c,"No app can open $original",Toast.LENGTH_LONG).show()}
	 }
	 var session by mutableStateOf<Session?>(null); private set; var error by mutableStateOf<String?>(null); private set; var busy by mutableStateOf(false); private set
 var messages by mutableStateOf(listOf<Msg>()); private set; var threads by mutableStateOf(listOf<Thread>()); private set; var users by mutableStateOf(listOf<AdminUser>()); private set; var activeThread by mutableStateOf<Thread?>(null); var draft by mutableStateOf(""); var lastId=0L
 var broadcast by mutableStateOf<BroadcastMessage?>(null); private set; var broadcasts by mutableStateOf(listOf<BroadcastMessage>()); private set; var liveHeadline by mutableStateOf(""); private set; var broadcastBusy by mutableStateOf(false); private set
 var avatarUrl by mutableStateOf<String?>(null); private set
 fun restore(c:Context){c.getSharedPreferences("brand_sms",0).getString("token",null)?.let{session=Session(it,c.getSharedPreferences("brand_sms",0).getString("name","")?:"",c.getSharedPreferences("brand_sms",0).getString("role","user")?:"user")}}
 fun login(c:Context,u:String,p:String)=viewModelScope.launch{busy=true;error=null;val r=call("/api/auth/login","POST",JSONObject().put("username",u).put("password",p).put("device","android"),null);busy=false;if(r.first){val j=JSONObject(r.second);val x=j.getJSONObject("user");val s=Session(j.getString("token"),x.optString("name",u),x.optString("role","user"));session=s;c.getSharedPreferences("brand_sms",0).edit().putString("token",s.token).putString("name",s.name).putString("role",s.role).putString("username",u).apply()}else error=r.second}
 fun logout(c:Context){session=null;messages=emptyList();c.getSharedPreferences("brand_sms",0).edit().clear().apply()}
 private fun applyPayload(j:JSONObject, replace:Boolean=false){
    val incoming=mutableListOf<Msg>(); val a=j.optJSONArray("messages")
    if(a!=null)for(i in 0 until a.length())incoming+=msg(a.getJSONObject(i))
    val deleted=mutableSetOf<Long>(); val d=j.optJSONArray("deleted_ids")
    if(d!=null)for(i in 0 until d.length())deleted+=d.getLong(i)
    val known=messages.map{it.id}.toSet();if(!replace&&incoming.any{it.id !in known&&!it.mine})alert(true)
    messages=(if(replace) incoming else messages+incoming).filterNot{it.id in deleted}.distinctBy{it.id}
    lastId=messages.maxOfOrNull{it.id}?:lastId
 }
 fun loadUser(first:Boolean=false)=viewModelScope.launch{val s=session?:return@launch;if(first)busy=true;val q=if(first||lastId==0L)"?limit=50" else "?after_id=$lastId";val r=call("/api/messages$q","GET",null,s.token);busy=false;if(r.first)applyPayload(JSONObject(r.second),first)else if(first)error=r.second}
 fun loadThreads()=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/staff/inbox?filter=all","GET",null,s.token);if(r.first){val a=JSONObject(r.second).optJSONArray("conversations");threads=buildList{if(a!=null)for(i in 0 until a.length()){val x=a.getJSONObject(i);add(Thread(x.getInt("id"),x.optString("name"),x.optString("last_preview"),x.optInt("unread_agent")))}}}}
 fun loadProfile()=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/me","GET",null,s.token);if(r.first){val u=JSONObject(r.second).optJSONObject("user");avatarUrl=u?.optString("avatar_url")?.takeIf{it.isNotBlank()}}}
 fun changePassword(old:String,new:String)=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/me/password","POST",JSONObject().put("old_password",old).put("new_password",new),s.token);if(!r.first)error=r.second}
 fun uploadAvatar(c:Context,uri:Uri)=viewModelScope.launch{val s=session?:return@launch;val tmp=File.createTempFile("avatar",".img",c.cacheDir);c.contentResolver.openInputStream(uri)?.use{input->tmp.outputStream().use{input.copyTo(it)}};val body=MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file","avatar.jpg",tmp.asRequestBody((c.contentResolver.getType(uri) ?: "image/jpeg").toMediaType())).build();val r=callForm("/api/me/avatar",body,s.token);tmp.delete();if(r.first)loadProfile()else error=r.second}
 fun loadBroadcasts()=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/broadcasts","GET",null,s.token);if(r.first){val a=JSONObject(r.second).optJSONArray("broadcasts");broadcasts=buildList{if(a!=null)for(i in 0 until a.length()){val b=a.getJSONObject(i);add(BroadcastMessage(b.getLong("id"),b.optString("text"),b.optLong("time")))}}}}
 fun loadBroadcast(c:Context)=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/broadcast/latest","GET",null,s.token);if(r.first){val j=JSONObject(r.second);val b=j.optJSONObject("broadcast");val seen=c.getSharedPreferences("brand_sms",0).getLong("dismissed_broadcast",0L);broadcast=if(b!=null&&b.optLong("id")>seen)BroadcastMessage(b.getLong("id"),b.optString("text"),b.optLong("time"))else null}}
 fun dismissBroadcast(c:Context){broadcast?.let{c.getSharedPreferences("brand_sms",0).edit().putLong("dismissed_broadcast",it.id).apply()};broadcast=null}
 fun loadLiveUpdate()=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/live-update/latest","GET",null,s.token);if(r.first){val b=JSONObject(r.second).optJSONObject("live_update");liveHeadline=b?.optString("text","")?.trim().orEmpty()}}
 fun sendBroadcast(text:String)=viewModelScope.launch{val s=session?:return@launch;broadcastBusy=true;val r=call("/api/admin/broadcast","POST",JSONObject().put("text",text),s.token);broadcastBusy=false;if(r.first){loadBroadcasts();appContext?.let{loadBroadcast(it)}}else error=r.second}
 fun sendLiveUpdate(text:String)=viewModelScope.launch{val s=session?:return@launch;broadcastBusy=true;val r=call("/api/admin/live-update","POST",JSONObject().put("text",text),s.token);broadcastBusy=false;if(r.first)loadLiveUpdate()else error=r.second}
 fun loadUsers()=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/admin/users","GET",null,s.token);if(r.first){val a=JSONObject(r.second).optJSONArray("users");users=buildList{if(a!=null)for(i in 0 until a.length()){val x=a.getJSONObject(i);add(AdminUser(x.getInt("id"),x.optString("name"),x.optString("username")))}}}}
 fun openThread(t:Thread)=viewModelScope.launch{activeThread=t;messages=emptyList();lastId=0;val s=session?:return@launch;val r=call("/api/staff/chat/${t.id}","GET",null,s.token);if(r.first)parse(JSONObject(r.second))}
 private fun parse(j:JSONObject){lastId=0;applyPayload(j,true)}
 private fun refreshActiveThread()=viewModelScope.launch{val s=session?:return@launch;val t=activeThread?:return@launch;val q=if(lastId==0L)"" else "?after_id=$lastId";val r=call("/api/staff/chat/${t.id}$q","GET",null,s.token);if(r.first)applyPayload(JSONObject(r.second),lastId==0L)}
 private fun msg(m:JSONObject): Msg {
    val ownRole = if (session?.role == "admin") "agent" else "user"
    val attachment = m.optJSONObject("file") ?: m.optJSONObject("image")
    return Msg(m.getLong("id"), m.optString("from") == ownRole, m.optString("text"), m.optLong("time"), m.optString("status", "sent"), m.optString("reaction", ""), attachment?.optString("name") ?: if (attachment != null) "Shared file" else null, attachment?.optString("mime"), attachment?.optString("url")?.takeIf{it.isNotBlank()})
 }
 fun send(){val text=draft.trim();if(text.isEmpty())return;draft="";viewModelScope.launch{val s=session?:return@launch;val path=if(s.role=="admin"&&activeThread!=null)"/api/staff/send/${activeThread!!.id}" else "/api/messages";val r=call(path,"POST",JSONObject().put("text",text).put("client_id",UUID.randomUUID().toString()),s.token);if(r.first){alert(false);if(s.role=="admin")openThread(activeThread!!)else loadUser(false)}else error=r.second}}
 fun sendFile(c:Context,uri:Uri){viewModelScope.launch{val s=session?:return@launch;val tmp=File.createTempFile("upload",".bin",c.cacheDir);c.contentResolver.openInputStream(uri)?.use{input->tmp.outputStream().use{input.copyTo(it)}};val body=MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("client_id",UUID.randomUUID().toString()).addFormDataPart("file",displayName(c,uri),tmp.asRequestBody((c.contentResolver.getType(uri) ?: "application/octet-stream").toMediaType())).build();val path=if(s.role=="admin"&&activeThread!=null)"/api/staff/send/${activeThread!!.id}" else "/api/messages";val r=callForm(path,body,s.token);tmp.delete();if(r.first){alert(false);if(s.role=="admin")activeThread?.let{openThread(it)}else loadUser(false)}else error=r.second}}
 fun createUser(name:String,user:String,pass:String)=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/admin/users","POST",JSONObject().put("name",name).put("username",user).put("password",pass),s.token);if(r.first)loadUsers()else error=r.second}
 fun resetUserPassword(id:Int,pass:String)=viewModelScope.launch{val s=session?:return@launch;val r=call("/api/admin/user-password/$id","POST",JSONObject().put("password",pass),s.token);if(!r.first)error=r.second}
 fun deleteMessage(id:Long)=viewModelScope.launch{val s=session?:return@launch;val p=if(s.role=="admin"&&activeThread!=null)"/api/staff/message/$id/delete" else "/api/messages/$id/delete";val r=call(p,"POST",JSONObject().put("message_id",id),s.token);if(r.first){messages=messages.filterNot{it.id==id};if(s.role=="admin")activeThread?.let{openThread(it)}else loadUser(true)}else error=r.second}
 fun react(id:Long,emoji:String)=viewModelScope.launch{val s=session?:return@launch;val path=if(s.role=="admin")"/api/staff/message/$id/reaction" else "/api/messages/$id/reaction";val r=call(path,"POST",JSONObject().put("reaction",emoji),s.token);if(r.first){messages=messages.map{if(it.id==id)it.copy(reaction=emoji)else it};if(s.role=="admin")activeThread?.let{openThread(it)}else loadUser(false)}else error=r.second}
 fun start(){viewModelScope.launch{while(session!=null){if(session!!.role=="admin"){if(activeThread!=null)refreshActiveThread()else loadThreads()}else { loadUser(false); appContext?.let { loadBroadcast(it) }; loadLiveUpdate() };delay(2500)}}}
 private suspend fun call(path:String,method:String,json:JSONObject?,token:String?):Pair<Boolean,String> = withContext(Dispatchers.IO) {
  try { val b=json?.toString()?.toRequestBody("application/json".toMediaType()); val q=Request.Builder().url(base+path).header("Authorization","Bearer ${token?:""}"); if(method=="POST") q.post(b ?: "{}".toRequestBody("application/json".toMediaType())) else q.get(); http.newCall(q.build()).execute().use { val z=it.body?.string() ?: "{}"; val j=JSONObject(z); Pair(j.optBoolean("ok",it.isSuccessful),if(j.optBoolean("ok",it.isSuccessful)) z else j.optString("message","Something went wrong")) } } catch(e:Exception) { Pair(false,"Connection problem. Please try again.") }
 }
 private suspend fun callForm(path:String,body:okhttp3.RequestBody,token:String): Pair<Boolean,String> = withContext(Dispatchers.IO) { try { val r=http.newCall(Request.Builder().url(base+path).header("Authorization","Bearer $token").post(body).build()).execute(); val z=r.body?.string() ?: "{}"; val j=runCatching { JSONObject(z) }.getOrNull(); Pair(r.isSuccessful && (j?.optBoolean("ok", true) ?: true), z) } catch(e:Exception) { Pair(false,e.message ?: "Upload failed") } }
}

@Composable fun BrandApp(vm:AppVm=viewModel()) { val c=LocalContext.current; LaunchedEffect(Unit){vm.attachContext(c);vm.restore(c)}; MaterialTheme(colorScheme=lightColorScheme(primary=Blue,secondary=Mint,background=Bg,surface=Color.White)){Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),color=Bg){when{vm.session==null->Login(vm,c);vm.session!!.role=="admin"->AdminHome(vm,c);else->UserChat(vm,c)}}}}

@Composable private fun Login(vm:AppVm,c:Context){
    var u by remember{mutableStateOf(c.getSharedPreferences("brand_sms",0).getString("username","") ?: "")}; var p by remember{mutableStateOf("")}
    Column(Modifier.fillMaxSize().padding(28.dp).imePadding(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
        Box(Modifier.size(92.dp).clip(RoundedCornerShape(28.dp)).background(Blue),contentAlignment=Alignment.Center){
            Surface(Modifier.size(62.dp),shape=CircleShape,color=Color.White.copy(alpha=.16f)){Box(contentAlignment=Alignment.Center){Icon(Icons.Default.VerifiedUser,null,tint=Color.White,modifier=Modifier.size(38.dp))}}
        }
        Spacer(Modifier.height(18.dp)); Text("BRAND SMS",style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.Bold,color=Blue)
        Text("Support workspace",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=Navy)
        Text("Fast, secure customer conversations",color=Color(0xFF6B7890)); Spacer(Modifier.height(24.dp))
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),colors=CardDefaults.cardColors(containerColor=Color.White),elevation=CardDefaults.cardElevation(2.dp)){
            Column(Modifier.padding(18.dp)){                OutlinedTextField(u,{u=it},label={Text("Username")},leadingIcon={Icon(Icons.Default.Person,"",tint=Blue)},singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp))
                Spacer(Modifier.height(10.dp)); OutlinedTextField(p,{p=it},label={Text("Password")},leadingIcon={Icon(Icons.Default.Lock,"",tint=Blue)},visualTransformation=PasswordVisualTransformation(),singleLine=true,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp))
                vm.error?.let{Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(top=8.dp))}; Spacer(Modifier.height(14.dp))
                Button({vm.login(c,u,p)},enabled=u.isNotBlank()&&p.isNotBlank()&&!vm.busy,modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(15.dp)){Icon(Icons.Default.Login,null);Spacer(Modifier.width(8.dp));Text("Sign in",fontWeight=FontWeight.Bold)}
            }
        }
        Spacer(Modifier.height(12.dp)); Text("Accounts are issued by your administrator",style=MaterialTheme.typography.labelSmall,color=Color(0xFF6B7890))
    }
}
@Composable private fun Header(title:String,subtitle:String,onLogout:()->Unit){Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(Blue),contentAlignment=Alignment.Center){Icon(Icons.Default.SupportAgent,null,tint=Color.White,modifier=Modifier.size(28.dp))};Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text(title,fontWeight=FontWeight.Bold,color=Navy);Text(subtitle,style=MaterialTheme.typography.bodySmall,color=Color(0xFF6B7890))};IconButton(onLogout){Icon(Icons.Default.Logout,"Logout",tint=Color(0xFF63728A))}}}

@Composable private fun UserChat(vm:AppVm,c:Context){
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{vm.sendFile(c,it)}}
    LaunchedEffect(Unit){vm.loadUser(true);vm.loadProfile();vm.loadBroadcast(c);vm.loadBroadcasts();vm.loadLiveUpdate();vm.start()}
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        LiveTicker(vm)
        Box(Modifier.weight(1f)) {
            when(tab) {
                0 -> ChatLayout(vm,c,"Support team","We usually reply quickly",{vm.logout(c)},{picker.launch(arrayOf("*/*"))})
                1 -> UpdatesScreen(vm)
                else -> SettingsScreen(vm,c,false,{vm.logout(c)})
            }
        }
        MainNav(tab,{tab=it},false,vm.broadcasts.size)
    }
    vm.broadcast?.let { BroadcastDialog(it, { vm.dismissBroadcast(c) }) }
}

@Composable private fun AdminHome(vm: AppVm, c: Context) {
    LaunchedEffect(Unit) { vm.loadThreads(); vm.loadUsers(); vm.loadProfile(); vm.loadBroadcasts(); vm.loadLiveUpdate(); vm.start() }
    var tab by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Header(if(tab==0) "Admin chats" else if(tab==1) "Updates" else "Admin settings", "Brand SMS Support") { vm.logout(c) }
        LiveTicker(vm)
        Box(Modifier.weight(1f)) { when(tab) { 0 -> AdminInbox(vm,c); 1 -> UpdatesScreen(vm); else -> SettingsScreen(vm,c,true,{vm.logout(c)}) } }
        MainNav(tab,{tab=it},true,vm.broadcasts.size)
    }
}

@Composable private fun BrandNavIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, selected: Boolean) {
    Surface(Modifier.size(if(selected) 42.dp else 34.dp),shape=RoundedCornerShape(13.dp),color=if(selected)tint.copy(alpha=.16f) else Color.Transparent){Box(contentAlignment=Alignment.Center){Icon(icon,null,tint=tint,modifier=Modifier.size(if(selected)26.dp else 23.dp))}}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun LiveTicker(vm:AppVm) {
    val headline=vm.liveHeadline.trim().takeIf{it.isNotEmpty()} ?: return
    Surface(Modifier.fillMaxWidth(),color=Color(0xFFEAF3FF),shadowElevation=1.dp){Row(Modifier.padding(horizontal=12.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Campaign,null,tint=Blue,modifier=Modifier.size(19.dp));Spacer(Modifier.width(8.dp));Text(headline,maxLines=1,modifier=Modifier.weight(1f).basicMarquee(),color=Navy,fontWeight=FontWeight.SemiBold)}}
}

@Composable private fun MainNav(tab:Int,onTab:(Int)->Unit,isAdmin:Boolean,updates:Int) {
    NavigationBar(containerColor=Color.White) {
        NavigationBarItem(selected=tab==0,onClick={onTab(0)},icon={BrandNavIcon(Icons.Default.Chat,Color(0xFF2878F0),tab==0)},label={Text("Chats")})
        NavigationBarItem(selected=tab==1,onClick={onTab(1)},icon={BadgedBox(badge={if(updates>0)Badge{Text(updates.coerceAtMost(99).toString())}}){BrandNavIcon(Icons.Default.Campaign,Color(0xFFE48A22),tab==1)}},label={Text("Updates")})
        NavigationBarItem(selected=tab==2,onClick={onTab(2)},icon={BrandNavIcon(Icons.Default.Settings,Color(0xFF8C55D9),tab==2)},label={Text("Settings")})
    }
}

@Composable private fun AdminInbox(vm:AppVm,c:Context) {
    var inboxQuery by remember { mutableStateOf("") }
    val filteredThreads=vm.threads.filter{inboxQuery.isBlank()||it.name.contains(inboxQuery,true)||it.preview.contains(inboxQuery,true)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{vm.sendFile(c,it)}}
    if(vm.activeThread==null){
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(inboxQuery,{inboxQuery=it},singleLine=true,leadingIcon={Icon(Icons.Default.Search,"Search inbox",tint=Blue)},placeholder={Text("Search chats")},modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),shape=RoundedCornerShape(15.dp))
            LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp)){items(filteredThreads){t->
                Card(onClick={vm.openThread(t)},modifier=Modifier.fillMaxWidth().padding(vertical=5.dp)){Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(44.dp).clip(CircleShape).background(Mint),contentAlignment=Alignment.Center){Text(t.name.take(1).uppercase(),fontWeight=FontWeight.Bold,color=Color.White)};Spacer(Modifier.width(12.dp));Column(Modifier.weight(1f)){Text(t.name,fontWeight=FontWeight.Bold);Text(t.preview.ifBlank{"No messages yet"},style=MaterialTheme.typography.bodySmall,color=Color(0xFF687790))};if(t.unread>0)Badge{Text(t.unread.toString())}}}
            }}
        }
    } else ChatLayout(vm,c,vm.activeThread!!.name,"Customer chat",{vm.activeThread=null},{picker.launch(arrayOf("*/*"))})
}

@Composable private fun UpdatesScreen(vm:AppVm) {
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Text("Updates",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=Navy,modifier=Modifier.padding(top=18.dp))
        Text("Broadcast announcements",color=Color(0xFF687790),modifier=Modifier.padding(top=3.dp,bottom=10.dp))
        if(vm.broadcasts.isEmpty()) Text("No updates yet",color=Color(0xFF687790),modifier=Modifier.padding(top=24.dp))
        else LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=16.dp)){items(vm.broadcasts,key={it.id}){b->Card(Modifier.fillMaxWidth().padding(vertical=5.dp),shape=RoundedCornerShape(16.dp)){Column(Modifier.padding(15.dp)){Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.Campaign,null,tint=Blue);Spacer(Modifier.width(8.dp));Text("Brand SMS Support",fontWeight=FontWeight.Bold,color=Navy);Spacer(Modifier.weight(1f));Text(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(b.time*1000)),style=MaterialTheme.typography.labelSmall,color=Color(0xFF687790))};Text(b.text,modifier=Modifier.padding(top=10.dp),color=Navy)}}}}
    }
}

@Composable private fun SettingsScreen(vm:AppVm,c:Context,isAdmin:Boolean,onLogout:()->Unit) {
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let{vm.uploadAvatar(c,it)}}
    var showPassword by remember{mutableStateOf(false)}
    var showBroadcast by remember{mutableStateOf(false)};var showLiveUpdate by remember{mutableStateOf(false)}
    var old by remember{mutableStateOf("")};var newPass by remember{mutableStateOf("")};var liveText by remember{mutableStateOf(vm.liveHeadline)}
    Column(Modifier.fillMaxSize().padding(16.dp)){
        Text("Settings",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=Navy)
        Card(Modifier.fillMaxWidth().padding(top=12.dp),shape=RoundedCornerShape(18.dp)){Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){if(vm.avatarUrl!=null)AsyncImage(model=ImageRequest.Builder(LocalContext.current).data(BuildConfig.BASE_URL.trimEnd('/')+vm.avatarUrl).addHeader("Authorization","Bearer ${vm.session?.token?:""}").build(),contentDescription="Profile photo",modifier=Modifier.size(64.dp).clip(CircleShape),contentScale=ContentScale.Crop)else Box(Modifier.size(64.dp).clip(CircleShape).background(Blue),contentAlignment=Alignment.Center){Icon(Icons.Default.Person,null,tint=Color.White,modifier=Modifier.size(34.dp))};Spacer(Modifier.width(14.dp));Column(Modifier.weight(1f)){Text(vm.session?.name?:"Account",fontWeight=FontWeight.Bold,color=Navy);Text(vm.session?.role?.replaceFirstChar{it.uppercase()}?:"User",color=Color(0xFF687790))};TextButton(onClick={picker.launch(arrayOf("image/*"))}){Text("Change photo")}}}
        OutlinedButton(onClick={showPassword=true},modifier=Modifier.fillMaxWidth().padding(top=12.dp)){Icon(Icons.Default.Lock,null);Spacer(Modifier.width(8.dp));Text("Change password")}
        if(isAdmin){
            OutlinedButton(onClick={showBroadcast=!showBroadcast},modifier=Modifier.fillMaxWidth().padding(top=12.dp),shape=RoundedCornerShape(14.dp)){Icon(Icons.Default.Campaign,null,tint=Color(0xFFE48A22));Spacer(Modifier.width(8.dp));Text(if(showBroadcast)"Hide Broadcast" else "Broadcast")}
            if(showBroadcast) BroadcastPanel(vm)
            OutlinedButton(onClick={showLiveUpdate=!showLiveUpdate;liveText=vm.liveHeadline},modifier=Modifier.fillMaxWidth().padding(top=8.dp),shape=RoundedCornerShape(14.dp)){Icon(Icons.Default.Timeline,null,tint=Blue);Spacer(Modifier.width(8.dp));Text(if(showLiveUpdate)"Hide Live Update" else "Live Update")}
            if(showLiveUpdate) LiveUpdatePanel(vm,liveText,{liveText=it})
            Text("Admin controls",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=Navy,modifier=Modifier.padding(top=22.dp));UserManager(vm,Modifier.weight(1f).fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp));Button(onClick=onLogout,modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFE85D75))){Icon(Icons.Default.Logout,null);Spacer(Modifier.width(8.dp));Text("Log out")}
    }
    if(showPassword)AlertDialog(onDismissRequest={showPassword=false},title={Text("Change password")},text={Column{OutlinedTextField(old,{old=it},label={Text("Current password")},visualTransformation=PasswordVisualTransformation(),singleLine=true);OutlinedTextField(newPass,{newPass=it},label={Text("New password (8+ characters)")},visualTransformation=PasswordVisualTransformation(),singleLine=true,modifier=Modifier.padding(top=8.dp))}},confirmButton={TextButton(onClick={vm.changePassword(old,newPass);old="";newPass="";showPassword=false},enabled=old.isNotBlank()&&newPass.length>=8){Text("Save")}},dismissButton={TextButton(onClick={showPassword=false}){Text("Cancel")}})
}

@Composable
private fun BroadcastPanel(vm: AppVm) {
    var text by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Campaign, null, tint = Blue)
                Spacer(Modifier.width(8.dp))
                Text("Broadcast all users", fontWeight = FontWeight.Bold, color = Navy)
            }
            OutlinedTextField(text, { text = it }, placeholder = { Text("Write an announcement") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp))
            Button(onClick = { vm.sendBroadcast(text.trim()); text = "" }, enabled = text.isNotBlank() && !vm.broadcastBusy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Default.Send, null); Spacer(Modifier.width(6.dp)); Text("Send broadcast")
            }
        }
    }
}

@Composable
private fun LiveUpdatePanel(vm: AppVm, text: String, onText: (String) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF3FF))) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.Timeline, null, tint = Blue); Spacer(Modifier.width(8.dp)); Text("Live headline ticker", fontWeight = FontWeight.Bold, color = Navy) }
            OutlinedTextField(text, onText, placeholder = { Text("Write the headline") }, minLines = 1, maxLines = 2, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp))
            Button(onClick = { vm.sendLiveUpdate(text.trim()) }, enabled = text.trim().isNotBlank() && !vm.broadcastBusy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Save, null); Spacer(Modifier.width(6.dp)); Text("Save Live Update") }
        }
    }
}

@Composable
private fun BroadcastDialog(b: BroadcastMessage, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Default.Campaign, null, tint = Blue) }, title = { Text("Brand SMS announcement") }, text = { Text(b.text) }, confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } })
}

@Composable
private fun UserManager(vm: AppVm, modifier: Modifier = Modifier) {
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var resetId by remember { mutableStateOf<Int?>(null) }
    var resetPass by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val filteredUsers = vm.users.filter { query.isBlank() || it.name.contains(query, true) || it.username.contains(query, true) }
    LazyColumn(modifier.padding(top = 8.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.size(40.dp), shape = RoundedCornerShape(12.dp), color = Blue.copy(alpha = .12f)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Group, null, tint = Blue) } }
                Spacer(Modifier.width(10.dp))
                Column { Text("App users", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Navy); Text("Create, search and reset accounts", color = Color(0xFF6B7890)) }
            }
        }
        item {
            OutlinedTextField(query,{query=it},singleLine=true,leadingIcon={Icon(Icons.Default.Search,"Search users",tint=Blue)},placeholder={Text("Search by name or username")},modifier=Modifier.fillMaxWidth().padding(top=12.dp),shape=RoundedCornerShape(15.dp))
        }
        items(filteredUsers, key = { it.id }) { u ->
            Card(Modifier.fillMaxWidth().padding(top = 8.dp), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(15.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(Modifier.size(38.dp), shape = CircleShape, color = Mint.copy(alpha = .18f)) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Person, null, tint = Mint) } }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) { Text(u.name, fontWeight = FontWeight.SemiBold, color = Navy); Text("@${u.username}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF6B7890)) }
                        TextButton(onClick = { resetId = if (resetId == u.id) null else u.id; resetPass = "" }) { Text(if (resetId == u.id) "Cancel" else "Reset") }
                    }
                    if (resetId == u.id) {
                        OutlinedTextField(resetPass, { resetPass = it }, label = { Text("New password (8+ characters)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                        Button(onClick = { vm.resetUserPassword(u.id, resetPass); resetPass = ""; resetId = null }, enabled = resetPass.length >= 8, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(12.dp)) { Text("Save new password") }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth().padding(top = 14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF3FF)), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.PersonAdd, null, tint = Blue); Spacer(Modifier.width(8.dp)); Text("Create new user", fontWeight = FontWeight.Bold, color = Navy) }
                    OutlinedTextField(name, { name = it }, label = { Text("Full name") }, leadingIcon = { Icon(Icons.Default.Badge, null, tint = Blue) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    OutlinedTextField(user, { user = it }, label = { Text("Username") }, leadingIcon = { Icon(Icons.Default.AccountCircle, null, tint = Blue) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    OutlinedTextField(pass, { pass = it }, label = { Text("Password (8+ characters)") }, leadingIcon = { Icon(Icons.Default.Lock, null, tint = Blue) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Button(onClick = { vm.createUser(name, user, pass); name = ""; user = ""; pass = "" }, enabled = name.isNotBlank() && user.length >= 3 && pass.length >= 8, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(13.dp)) { Icon(Icons.Default.PersonAdd, null); Spacer(Modifier.width(6.dp)); Text("Create user") }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatLayout(vm: AppVm, c: Context, title: String, subtitle: String, onBack: () -> Unit, onAttach: () -> Unit) {
    val list = rememberLazyListState()
    var selected by remember { mutableStateOf<Msg?>(null) }
    var selectedImage by remember { mutableStateOf<Msg?>(null) }
    LaunchedEffect(vm.messages.lastOrNull()?.id) { if (vm.messages.isNotEmpty()) { kotlinx.coroutines.yield(); list.animateScrollToItem(vm.messages.lastIndex) } }
    Column(modifier = Modifier.fillMaxSize().background(Bg)) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(if (vm.session?.role == "admin") Icons.Default.ArrowBack else Icons.Default.SupportAgent, "Back", tint = Blue) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, color = Navy)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color(0xFF6B7890))
            }
            if (vm.session?.role != "admin") Icon(Icons.Default.Lock, null, tint = Mint)
        }
        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            state = list,
            contentPadding = PaddingValues(vertical = 15.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(vm.messages, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                    Column(horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                        Surface(
                            color = if (m.mine) Blue else Color.White,
                            shape = RoundedCornerShape(18.dp, 18.dp, if (m.mine) 4.dp else 18.dp, 18.dp),
                            shadowElevation = if (m.mine) 0.dp else 1.dp,
                            modifier = Modifier.combinedClickable(onClick = { if (m.fileUrl != null) { if (m.fileMime?.startsWith("image/") == true) selectedImage = m else vm.openAttachment(c, m) } }, onLongClick = { selected = m })
                        ) {
                            Column(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                                if (m.fileUrl != null && m.fileMime?.startsWith("image/") == true) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(BuildConfig.BASE_URL.trimEnd('/') + m.fileUrl)
                                            .addHeader("Authorization", "Bearer ${vm.session?.token ?: ""}")
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = "Shared photo",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.sizeIn(maxWidth = 260.dp, maxHeight = 220.dp).clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                m.fileName?.let { fileName ->
                                    if (m.fileMime?.startsWith("image/") != true) Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.InsertDriveFile, null, tint = if (m.mine) Color.White else Blue, modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(fileName, color = if (m.mine) Color.White else Navy, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                if (m.fileUrl != null && m.fileMime?.startsWith("image/") != true) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { vm.downloadAttachment(c, m) }) { Text("Download", color = if (m.mine) Color.White else Blue) }
                                        TextButton(onClick = { vm.openAttachment(c, m) }) { Text("Open", color = if (m.mine) Color.White else Blue) }
                                    }
                                }
                                if (m.text.isNotBlank()) Text(m.text, color = if (m.mine) Color.White else Navy)
                            }
                        }
                        if (m.reaction.isNotBlank()) {
                            Surface(color = Color.White, shape = CircleShape, shadowElevation = 2.dp, modifier = Modifier.offset(y = (-7).dp)) {
                                Text(m.reaction, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        if (m.mine) Text(if (m.status == "read") "✓✓" else "✓", style = MaterialTheme.typography.labelSmall, color = if (m.status == "read") Blue else Color(0xFF7A8AA4))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color.White).padding(10.dp), verticalAlignment = Alignment.Bottom) {
            IconButton(onClick = onAttach) { Icon(Icons.Default.AttachFile, "Attach photo", tint = Color(0xFF63728A)) }
            OutlinedTextField(value = vm.draft, onValueChange = { vm.draft = it }, placeholder = { Text("Message") }, modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(22.dp))
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { vm.send() }, enabled = vm.draft.isNotBlank(), modifier = Modifier.size(48.dp).clip(CircleShape).background(Blue)) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White) }
        }
    }
    selected?.let { m ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Message options") },
            text = {
                Column {
                    Text("Reaction", style = MaterialTheme.typography.labelLarge, color = Color(0xFF687790))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        listOf("👍", "❤️", "😂", "😮", "😢").forEach { emoji ->
                            TextButton(onClick = { selected = null; vm.react(m.id, emoji) }) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                    if (m.mine || vm.session?.role == "admin") {
                        TextButton(onClick = { selected = null; vm.deleteMessage(m.id) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Delete message", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } }
        )
    }
    selectedImage?.let { m ->
        Dialog(onDismissRequest = { selectedImage = null }) {
            Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current).data(BuildConfig.BASE_URL.trimEnd('/') + m.fileUrl).addHeader("Authorization", "Bearer ${vm.session?.token ?: ""}").crossfade(true).build(),
                        contentDescription = "Full photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    )
                    IconButton(onClick = { selectedImage = null }, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(alpha = .45f), CircleShape)) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                }
            }
        }
    }
}
