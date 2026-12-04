package org.retros.console.frontend

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.*
import android.webkit.*
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import org.retros.console.theme.ConsoleWindow
import org.retros.console.theme.glassLight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.retros.console.library.MediaFile
import org.retros.console.theme.ConsoleButton
import org.retros.console.theme.LocalTokens
import java.io.ByteArrayInputStream
import kotlin.math.*

@Composable fun MediaReader(file: MediaFile, close: ()->Unit) {
    val context=LocalContext.current
    ConsoleWindow(close) {
        val tokens=LocalTokens.current
        val shape=RoundedCornerShape(12.dp)
        Column(Modifier.fillMaxSize().background(tokens.background).padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().background(tokens.panel,shape).glassLight(shape).padding(horizontal=12.dp,vertical=4.dp),
                horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
                ConsoleButton("Close",close,compact=true)
                Text(file.name,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,color=tokens.text)
            }
            when {
                org.retros.console.library.GameMedia.directory(file.kind)=="images" ->
                    coil.compose.AsyncImage(Uri.parse(file.uri),file.name,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                file.name.endsWith(".pdf",true) -> PdfPages(file)
                else -> DisposableGuide(context,file)
            }
        }
    }
}

@Composable private fun PdfPages(file: MediaFile) {
    val ctx=LocalContext.current
    var page by rememberSaveable(file.uri){mutableIntStateOf(0)}
    var zoom by rememberSaveable(file.uri){mutableIntStateOf(1)}
    var pages by remember(file.uri){mutableIntStateOf(0)}
    var bitmap by remember(file.uri){mutableStateOf<Bitmap?>(null)}
    var error by remember(file.uri){mutableStateOf("")}
    LaunchedEffect(file.uri,page,zoom) {
        try {
            val rendered=withContext(Dispatchers.IO) {
                val fd=requireNotNull(ctx.contentResolver.openFileDescriptor(Uri.parse(file.uri),"r"))
                fd.use { PdfRenderer(it).use { pdf->
                    val count=pdf.pageCount
                    pdf.openPage(page.coerceIn(0,count-1)).use { p->
                        val scale=minOf(zoom*1550f/max(p.width,p.height),sqrt(5_000_000.0/(p.width.toDouble()*p.height)).toFloat())
                        val b=Bitmap.createBitmap(max(1,(p.width*scale).toInt()),max(1,(p.height*scale).toInt()),Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);count to b
                    }
                }}
            }
            pages=rendered.first;bitmap=rendered.second;error=""
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){error="This PDF could not be opened. Check the file and reconnect its storage."}
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        ConsoleButton("Previous",{page--},enabled=page>0,compact=true)
        if(pages>0)Text("${page+1} / $pages",Modifier.align(Alignment.CenterVertically),color=LocalTokens.current.text)
        ConsoleButton("Next",{page++},enabled=page+1<pages,compact=true)
        ConsoleButton(if(zoom==1)"Zoom in" else "Fit page",{zoom=if(zoom==1)2 else 1},compact=true)
    }
    val scroll=rememberScrollState()
    org.retros.console.input.ControllerScrollTarget(scroll,10)
    LaunchedEffect(page){scroll.scrollTo(0)}
    if(error.isNotEmpty())Text(error) else bitmap?.let { b->
        if(zoom==1)Image(b.asImageBitmap(),"Page ${page+1}",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else Column(Modifier.fillMaxSize().verticalScroll(scroll)){Image(b.asImageBitmap(),"Page ${page+1}",Modifier.fillMaxWidth().aspectRatio(b.width.toFloat()/b.height),contentScale=ContentScale.FillWidth)}
    }
}

@Composable private fun DisposableGuide(context: Context,file: MediaFile) {
    val guide=remember(file.uri){GuideView(context,Uri.parse(file.uri))}
    DisposableEffect(guide){onDispose{guide.close()}}
    AndroidView(factory={guide},modifier=Modifier.fillMaxSize())
}

private class GuideView(ctx:Context,private val source:Uri): FrameLayout(ctx) {
    private val web=WebView(ctx)
    private var cx=0f;private var cy=0f;private var dx=0f;private var dy=0f;private var scrolling=0f
    private var pointed=false
    private val overlay=object:View(ctx){
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:android.graphics.Canvas) {if(pointed){paint.color=Color.BLACK;canvas.drawCircle(cx,cy,9f,paint);paint.color=Color.WHITE;canvas.drawCircle(cx,cy,6f,paint)}}
    }
    private val tick=object:Runnable { override fun run(){
        if(!isAttachedToWindow || (dx==0f&&dy==0f&&scrolling==0f))return
        cx=(cx+dx*22).coerceIn(0f,width.toFloat());cy=(cy+dy*22).coerceIn(0f,height.toFloat())
        if(scrolling!=0f)web.scrollBy(0,(scrolling*32).toInt())
        overlay.invalidate();postOnAnimation(this)
    }}
    init {
        addView(web,LayoutParams(-1,-1));addView(overlay,LayoutParams(-1,-1))
        web.settings.apply {javaScriptEnabled=true;allowFileAccess=false;allowContentAccess=false;domStorageEnabled=false
            builtInZoomControls=true;displayZoomControls=false;useWideViewPort=true;loadWithOverviewMode=true;blockNetworkLoads=true}
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView,r:WebResourceRequest)=r.url.scheme!="https" || r.url.host!="guide.retros.invalid"
            override fun shouldInterceptRequest(view:WebView,r:WebResourceRequest):WebResourceResponse {
                fun denied()=WebResourceResponse("text/plain","UTF-8",404,"Unavailable",emptyMap(),ByteArrayInputStream(byteArrayOf()))
                val u=r.url
                if(r.method!="GET" || u.scheme!="https" || u.host!="guide.retros.invalid")return denied()
                return try {
                    val path=u.pathSegments
                    if(path.isEmpty() || path.size>8 || path.any { it.isBlank() || it=="." || it==".." || '/' in it || '\\' in it })return denied()
                    val main=path==listOf("index.html")
                    val target=if(main)source else {
                        if(source.scheme=="file"){
                            val base=java.io.File(requireNotNull(source.path)).canonicalFile.parentFile ?: return denied()
                            val child=java.io.File(base,path.joinToString("/")).canonicalFile
                            if(!child.toPath().startsWith(base.toPath()) || !child.isFile)return denied()
                            Uri.fromFile(child)
                        } else {
                        if(!DocumentsContract.isDocumentUri(ctx,source) || source.authority!="com.android.externalstorage.documents")return denied()
                        val parent=DocumentsContract.getDocumentId(source).substringBeforeLast('/')
                        DocumentsContract.buildDocumentUriUsingTree(source,parent+"/"+path.joinToString("/"))
                        }
                    }
                    val mime=if(main)"text/html" else when(path.last().substringAfterLast('.').lowercase()){
                        "css"->"text/css";"js"->"text/javascript";"jpg","jpeg"->"image/jpeg";"png"->"image/png";"webp"->"image/webp";"svg"->"image/svg+xml";"html","htm"->"text/html";"woff","woff2"->"font/"+path.last().substringAfterLast('.');"ttf"->"font/ttf";"gif"->"image/gif";"json"->"application/json";else->return denied()}
                    val stream=ctx.contentResolver.openInputStream(target) ?: return denied()
                    WebResourceResponse(mime,if(mime.startsWith("text"))"UTF-8" else null,200,"OK",mapOf("Content-Security-Policy" to "default-src 'self' data: blob:; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; connect-src 'self'; font-src 'self' data:; frame-src 'none'; form-action 'none'"),stream)
                } catch(_:Exception){denied()}
            }
        }
        web.loadUrl("https://guide.retros.invalid/index.html");web.isFocusableInTouchMode=true;web.requestFocus()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int){super.onSizeChanged(w,h,ow,oh);cx=w/2f;cy=h/2f}
    override fun dispatchGenericMotionEvent(e:MotionEvent):Boolean {
        if(!e.isFromSource(InputDevice.SOURCE_JOYSTICK))return super.dispatchGenericMotionEvent(e)
        val alt=e.device?.getMotionRange(MotionEvent.AXIS_RX)!=null && e.device?.getMotionRange(MotionEvent.AXIS_RY)!=null
        fun axis(id:Int)=e.getAxisValue(id).takeIf {abs(it)>.2f} ?: 0f
        dx=axis(if(alt)MotionEvent.AXIS_RX else MotionEvent.AXIS_Z);dy=axis(if(alt)MotionEvent.AXIS_RY else MotionEvent.AXIS_RZ)
        scrolling=axis(MotionEvent.AXIS_Y);if(dx!=0f || dy!=0f)pointed=true
        removeCallbacks(tick);postOnAnimation(tick);return true
    }
    override fun dispatchKeyEvent(e:KeyEvent):Boolean {
        if(pointed && e.keyCode in setOf(KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_DPAD_CENTER)) {
            if(e.action==KeyEvent.ACTION_UP){val now=SystemClock.uptimeMillis();for(a in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val tap=MotionEvent.obtain(now,now,a,cx,cy,0);web.dispatchTouchEvent(tap);tap.recycle() }}
            return true
        }
        return super.dispatchKeyEvent(e)
    }
    fun close(){removeCallbacks(tick);web.stopLoading();removeView(web);web.destroy()}
}

@Composable fun VideoPreview(file: MediaFile, modifier: Modifier=Modifier) {
    val context=LocalContext.current;val owner=LocalLifecycleOwner.current
    val view=remember(file.uri){ClipPreview(context,Uri.parse(file.uri))}
    DisposableEffect(view,owner){
        val observer=LifecycleEventObserver { _,_->view.visible(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
        owner.lifecycle.addObserver(observer);view.visible(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose{owner.lifecycle.removeObserver(observer);view.releasePlayer()}
    }
    AndroidView(factory={view},modifier=modifier)
}

/** A TextureView participates in Compose scrolling, clipping and dialog composition. */
private class ClipPreview(context:Context,private val uri:Uri):android.view.TextureView(context),android.view.TextureView.SurfaceTextureListener {
    private var player:android.media.MediaPlayer?=null
    private var surface:android.view.Surface?=null
    private var ready=false
    private var shown=false
    init{surfaceTextureListener=this;isOpaque=false}
    fun visible(value:Boolean){shown=value;val p=player ?: return;if(ready){if(value)p.start() else if(p.isPlaying)p.pause()}}
    private fun fit(w:Int,h:Int){
        val p=player ?: return
        if(w<=0 || h<=0 || p.videoWidth<=0 || p.videoHeight<=0)return
        val ratio=(p.videoWidth.toFloat()/p.videoHeight)/(w.toFloat()/h)
        setTransform(android.graphics.Matrix().apply{setScale(minOf(1f,ratio),minOf(1f,1f/ratio),w*.5f,h*.5f)})
    }
    override fun onSurfaceTextureAvailable(texture:android.graphics.SurfaceTexture,w:Int,h:Int){
        releasePlayer()
        surface=android.view.Surface(texture)
        val p=android.media.MediaPlayer();player=p
        try{p.setSurface(surface);p.setVolume(0f,0f);p.isLooping=true
            p.setOnPreparedListener {if(player===it){ready=true;fit(width,height);if(shown)it.start()}}
            p.setOnVideoSizeChangedListener {_,_,_->fit(width,height)}
            p.setOnErrorListener {_,_,_->releasePlayer();true}
            p.setDataSource(context,uri);p.prepareAsync()
        }catch(_:Exception){releasePlayer()}
    }
    override fun onSurfaceTextureSizeChanged(texture:android.graphics.SurfaceTexture,w:Int,h:Int){fit(w,h)}
    override fun onSurfaceTextureDestroyed(texture:android.graphics.SurfaceTexture):Boolean{releasePlayer();return true}
    override fun onSurfaceTextureUpdated(texture:android.graphics.SurfaceTexture){}
    fun releasePlayer(){ready=false;player?.release();player=null;surface?.release();surface=null}
}
