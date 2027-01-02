package me.rerere.rikkahub.service.scanner
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
internal object PlantNetLookup {
    private fun redactedJpeg(context:Context, raw:String):ByteArray {
        val uri=Uri.parse(raw); require(uri.scheme=="file" && uri.authority.isNullOrEmpty())
        val f=File(requireNotNull(uri.path)).canonicalFile
        require(f.parentFile==File(context.filesDir,"upload").canonicalFile && f.isFile && f.length() in 1L..PlantNetClient.MAX_INPUT.toLong())
        val bmp=ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)){ d,info,_ ->
            val w=info.size.width; val h=info.size.height
            require(w in 1..32768 && h in 1..32768 && w.toLong()*h<=100_000_000L)
            val scale=minOf(1.0,1600.0/maxOf(w,h))
            d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            d.setTargetSize((w*scale).roundToInt().coerceAtLeast(1),(h*scale).roundToInt().coerceAtLeast(1)); d.setOnPartialImageListener{false}
        }
        return try { ByteArrayOutputStream().use { out -> require(bmp.compress(Bitmap.CompressFormat.JPEG,90,out)); require(out.size() in 4..PlantNetClient.MAX_INPUT); out.toByteArray() } } finally { bmp.recycle() }
    }
    suspend fun lookupConfirmed(context:Context,id:Uuid,revision:Long,displayedUri:String):PlantNetResult = withContext(Dispatchers.IO) {
        val jobs=SmartScanJobs.get(context)
        try {
            val secret=PlantNetKeyStore.key() ?: return@withContext PlantNetResult(PlantNetStatus.MissingKey)
            val current=jobs.checkedPlantPhoto(id,revision)?.takeIf{ it==displayedUri } ?: return@withContext PlantNetResult(PlantNetStatus.InvalidPhoto)
            val bytes=redactedJpeg(context,current)
            currentCoroutineContext().ensureActive()
            if(jobs.checkedPlantPhoto(id,revision)!=current) return@withContext PlantNetResult(PlantNetStatus.InvalidPhoto)
            val result=PlantNetClient.identify(secret,bytes)
            if(jobs.checkedPlantPhoto(id,revision)!=current) PlantNetResult(PlantNetStatus.InvalidPhoto) else result
        } catch (e:CancellationException){ throw e } catch (_:Exception){ PlantNetResult(PlantNetStatus.Unavailable) }
          catch (_:OutOfMemoryError) { PlantNetResult(PlantNetStatus.Unavailable) }
    }
}
