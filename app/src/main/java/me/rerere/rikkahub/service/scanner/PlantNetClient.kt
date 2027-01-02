package me.rerere.rikkahub.service.scanner
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal object PlantNetClient {
    private val endpoint="https://my-api.plantnet.org/v2/identify/all".toHttpUrl()
    private const val MAX_RESPONSE=256*1024L
    const val MAX_INPUT=6*1024*1024
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8,TimeUnit.SECONDS).writeTimeout(12,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).callTimeout(25,TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val sent=chain.request().tag(AtomicBoolean::class.java)
                if (sent == null || !sent.compareAndSet(false,true)) throw IOException("Duplicate plant query blocked")
                chain.proceed(chain.request())
            }.build()
    }
    private val photoHttp by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).build()
    }
    /** Public provider-returned reference, no key, original photo, or user metadata. */
    suspend fun publicThumbnail(raw: String): ByteArray? {
        if (!PlantNetParser.allowedReferenceUrl(raw)) return null
        return suspendCancellableCoroutine { cont ->
            val call=photoHttp.newCall(Request.Builder().url(raw).header("Accept","image/jpeg, image/png").build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object:Callback {
                override fun onFailure(call:Call,e:IOException) { if(cont.isActive) cont.resume(null) }
                override fun onResponse(call:Call,response:Response) {
                    val bytes=try { response.use { res ->
                        if (!res.isSuccessful || res.body.contentLength()>1_048_576L) return@use null
                        val source=res.body.source()
                        if(source.request(1_048_577L)) return@use null
                        val data=source.readByteArray()
                        val jpeg=data.size>=4 && data[0]==0xff.toByte() && data[1]==0xd8.toByte() && data[data.lastIndex-1]==0xff.toByte() && data.last()==0xd9.toByte()
                        val png=data.size>=24 && data.copyOfRange(0,8).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))
                        data.takeIf { jpeg || png }
                    } } catch (_:Exception) { null }
                    if(cont.isActive) cont.resume(bytes)
                }
            })
        }
    }
    suspend fun identify(key:String, jpeg:ByteArray):PlantNetResult = identifyAt(endpoint,key,jpeg)
    internal suspend fun identifyAt(url:HttpUrl,key:String,jpeg:ByteArray):PlantNetResult {
        if (key.length !in 8..256 || key.any { it.code !in 33..126 }) return PlantNetResult(PlantNetStatus.MissingKey)
        if (jpeg.size !in 4..MAX_INPUT || jpeg[0]!=0xff.toByte() || jpeg[1]!=0xd8.toByte() || jpeg[jpeg.lastIndex-1]!=0xff.toByte() || jpeg.last()!=0xd9.toByte()) return PlantNetResult(PlantNetStatus.InvalidPhoto)
        val query=url.newBuilder().addQueryParameter("api-key",key).addQueryParameter("include-related-images","true")
            .addQueryParameter("nb-results","3").addQueryParameter("lang","en").addQueryParameter("no-reject","false").build()
        val body=MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("images","plant.jpg",jpeg.toRequestBody("image/jpeg".toMediaType()))
            .addFormDataPart("organs","auto").build()
        val request=Request.Builder().url(query).header("Accept","application/json").tag(AtomicBoolean::class.java,AtomicBoolean(false)).post(body).build()
        return suspendCancellableCoroutine { cont ->
            val call=http.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object:Callback {
                override fun onFailure(call:Call,e:IOException) { if(cont.isActive) cont.resume(PlantNetResult(PlantNetStatus.Unavailable)) }
                override fun onResponse(call:Call,response:Response) {
                    val result=try { response.use { res ->
                        when(res.code) {
                            200 -> {
                                val bodyRes=res.body
                                if(bodyRes.contentLength()>MAX_RESPONSE) return@use PlantNetResult(PlantNetStatus.Unavailable)
                                val bits=bodyRes.source()
                                if(bits.request(MAX_RESPONSE+1)) PlantNetResult(PlantNetStatus.Unavailable) else PlantNetParser.parse(bits.readUtf8())
                            }
                            400,413,415,422 -> PlantNetResult(PlantNetStatus.InvalidPhoto)
                            401,403 -> PlantNetResult(PlantNetStatus.InvalidKey)
                            404 -> PlantNetResult(PlantNetStatus.NoMatch)
                            429 -> PlantNetResult(PlantNetStatus.QuotaExceeded)
                            else -> PlantNetResult(PlantNetStatus.Unavailable)
                        }
                    } } catch (_:Exception) { PlantNetResult(PlantNetStatus.Unavailable) }
                    if(cont.isActive) cont.resume(result)
                }
            })
        }
    }
}
