package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import me.rerere.rikkahub.ui.components.chat.referenceLabel
import me.rerere.rikkahub.service.scanner.*
import kotlin.uuid.Uuid

/** Optional BYOK plant identification. Never invokes on initial composition or a background worker. */
@Composable internal fun PlantNetScanCard(scan: SmartScanJob, onCandidate: (String?) -> Unit) {
    key(scan.id, scan.revision) { PlantNetSession(scan, onCandidate) }
}

@Composable private fun PlantNetSession(scan: SmartScanJob, onCandidate: (String?) -> Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val jobs=remember(context){SmartScanJobs.get(context)}
    val id=Uuid.parse(scan.id)
    val hi=scan.language=="hi"
    fun t(h:String,e:String)=if(hi)h else e
    var configured by remember { mutableStateOf(false) }
    var keyEdit by remember { mutableStateOf(false) }
    var keyInput by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var busy by remember(scan.id,scan.revision) { mutableStateOf(false) }
    var reviewedUri by remember(scan.id,scan.revision) { mutableStateOf<String?>(null) }
    var result by remember(scan.id,scan.revision) { mutableStateOf<PlantNetResult?>(null) }
    var thumbnails by remember(result) { mutableStateOf<Map<String,ByteArray>>(emptyMap()) }
    var loadingImages by remember(result) { mutableStateOf(false) }
    var zoom by remember(result) { mutableStateOf<NamedReference?>(null) }
    var loadWithResult by remember { mutableStateOf(false) }
    var attempted by remember(result) { mutableStateOf(false) }
    val uriHandler=LocalUriHandler.current
    LaunchedEffect(Unit) { configured=runCatching { PlantNetKeyStore.configured() }.getOrDefault(false) }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(t("पौधे की वैकल्पिक पहचान · Pl@ntNet","Optional plant identification · Pl@ntNet"),style=MaterialTheme.typography.titleSmall)
        Text(t("आपकी अपनी API key चाहिए। कोटा आपके खाते पर निर्भर है। कोई भुगतान अपने आप नहीं होगा। स्थानीय जाँच अलग से उपलब्ध है।",
            "Requires your own API key. Quota depends on your plan, nothing is billed automatically. Local analysis remains available."),style=MaterialTheme.typography.bodySmall)
        TextButton(enabled=!busy,onClick={keyInput="";error=false;keyEdit=true}) {Text(if(configured)t("API key प्रबंधित करें","Manage API key") else t("अपनी API key जोड़ें","Add your API key"))}
        if(configured) OutlinedButton(enabled=!busy,onClick={scope.launch {
            loadWithResult=false; reviewedUri=jobs.checkedPlantPhoto(id,scan.revision); error=reviewedUri==null
        }}) {Text(t("पौधे की ऑनलाइन पहचान (अनुमति)","Identify plant online (review)"))}
        if(busy) { LinearProgressIndicator(Modifier.fillMaxWidth());Text(t("Pl@ntNet से परिणाम आ रहा है…","Waiting for Pl@ntNet result…")) }
        if(error) Text(t("फ़ोटो या सेटअप उपलब्ध नहीं। स्थानीय जाँच सुरक्षित है।","Photo or setup unavailable. Local results are unchanged."),color=MaterialTheme.colorScheme.error)
        result?.let { answer ->
            Text(when(answer.status) {
                PlantNetStatus.Match -> t("संभावित पौधे · पुष्टि नहीं","Plant candidates · not confirmed")
                PlantNetStatus.QuotaExceeded -> t("API कोटा खत्म। स्थानीय जाँच देखें।","API quota exhausted. Use local analysis.")
                PlantNetStatus.NoMatch -> t("विश्वसनीय पौधा पहचान नहीं मिली।","No plant match returned.")
                PlantNetStatus.InvalidKey,PlantNetStatus.MissingKey -> t("API key जाँचें।","Check your API key.")
                else -> t("ऑनलाइन पहचान उपलब्ध नहीं।","Online identification unavailable.")
            })
            answer.remaining?.let{Text(t("प्रदाता का शेष कोटा: $it","Provider-reported remaining quota: $it"))}
            answer.candidates.forEach { candidate ->
                Text(referenceLabel(candidate.scientificName, hi), style = MaterialTheme.typography.titleMedium)
                if (candidate.scientificName == "Cynodon dactylon") {
                    Text(t("मिलान के लिए पतली पत्तियाँ, ज़मीन पर फैलते तने और उँगलियों जैसे फूलों के गुच्छे देखें। ये जाँच के संकेत हैं।",
                        "Check for narrow blades, creeping runners and finger-like flower spikes. These are traits to check, not findings from your photo."))
                }
                if(candidate.commonNames.isNotEmpty()) Text(candidate.commonNames.joinToString(", "))
                Text(t("प्रदाता का रैंकिंग स्कोर: ${candidate.score}. यह निदान या गारंटी नहीं है।","Provider ranking score: ${candidate.score}. Not a diagnosis or guarantee."),style=MaterialTheme.typography.bodySmall)
                if (me.rerere.rikkahub.data.ai.FarmPublicReference.endpoint(candidate.scientificName) != null) {
                    TextButton(onClick = { onCandidate(candidate.scientificName) }) {
                        Text(t("इस नाम पर AI से पूछें", "Ask AI about this candidate"))
                    }
                    me.rerere.rikkahub.ui.components.chat.ConfirmedTaxonReference(candidate.scientificName,hi)
                }
            }
            val refs = answer.namedPhotos(SmartScanAdminPrefs.read(context).referenceLimit)
            if (refs.isNotEmpty()) {
                Text(t("संभावित प्रजातियों की संदर्भ फ़ोटो", "Reference photos by candidate"), style = MaterialTheme.typography.titleSmall)
                fun loadPhotos() {
                    if (loadingImages) return
                    loadingImages = true
                    scope.launch {
                        try {
                            refs.filterNot { it.photo.url in thumbnails }.chunked(2).forEach { batch ->
                                coroutineScope {
                                    batch.forEach { named ->
                                        launch thumbnail@{
                                            val url = named.photo.url
                                            val data = PlantNetClient.publicThumbnail(url) ?: return@thumbnail
                                            val valid = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                                android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, options)
                                                options.outWidth in 1..4096 && options.outHeight in 1..4096 &&
                                                    options.outWidth.toLong() * options.outHeight <= 8_000_000L
                                            }
                                            if (valid) thumbnails = thumbnails + (url to data)
                                        }
                                    }
                                }
                            }
                        } finally { loadingImages = false; attempted = true }
                    }
                }
                LaunchedEffect(answer) { if (loadWithResult) loadPhotos() }
                if (loadingImages) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (thumbnails.size < refs.size) TextButton(onClick = { loadPhotos() }) {
                    Text(if (attempted) t("बाकी तस्वीरें फिर लोड करें", "Retry missing photos")
                        else t("सार्वजनिक तस्वीरें लोड करें", "Load public reference photos"))
                }
                LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    items(refs,key={it.photo.url}){named ->
                        val ref = named.photo
                        Card(Modifier.width(228.dp)){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(referenceLabel(named.species, hi), style = MaterialTheme.typography.titleSmall)
                                thumbnails[ref.url]?.let{bytes->
                                    AsyncImage(model=ImageRequest.Builder(context).data(bytes).size(512).memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build(),
                                        contentDescription=ref.citation,contentScale=ContentScale.Fit,modifier=Modifier.fillMaxWidth().height(150.dp).clickable{zoom=named})
                                }
                                Text(ref.author);Text(ref.license);Text(ref.citation,style=MaterialTheme.typography.bodySmall)
                                TextButton(onClick={runCatching{uriHandler.openUri(ref.url)}}){Text(t("Pl@ntNet स्रोत","Open Pl@ntNet source"))}
                            }
                        }
                    }
                }
            }
        }
    }
    if(keyEdit) AlertDialog(onDismissRequest={keyEdit=false;keyInput=""}, title={Text(t("अपनी Pl@ntNet API key","Your Pl@ntNet API key"))},text={
        Column {
            Text(t("इस फ़ोन पर एन्क्रिप्टेड रखी जाएगी। सहेजने पर कोई फोटो नहीं भेजी जाती।","Encrypted on this phone. Saving does not send any photo."))
            OutlinedTextField(keyInput,{keyInput=it.take(256)},visualTransformation=PasswordVisualTransformation(),singleLine=true)
            if(configured)TextButton(onClick={scope.launch{try { PlantNetKeyStore.remove();configured=false;keyEdit=false } catch(_:Exception){error=true} finally {keyInput=""}}}){Text(t("सहेजी key हटाएँ","Remove saved key"))}
        }
    },confirmButton={TextButton(enabled=PlantNetKeyStore.valid(keyInput.trim()),onClick={scope.launch{
        try{PlantNetKeyStore.save(keyInput);configured=true;keyEdit=false}catch(_:Exception){error=true}finally{keyInput=""}
    }}){Text(t("सहेजें","Save"))}},dismissButton={TextButton(onClick={keyEdit=false;keyInput=""}){Text(t("रद्द करें","Cancel"))}})
    reviewedUri?.let{uri->AlertDialog(onDismissRequest={reviewedUri=null},title={Text(t("यह फ़ोटो Pl@ntNet को भेजें?","Send this photo to Pl@ntNet?"))},text={
        Column { Text(t("केवल इस चैट की चुनी फ़ोटो की GPS/EXIF-रहित JPEG कॉपी, आपके खाते से यूरोप के Pl@ntNet सेवा को जाएगी। कोई अन्य रिकॉर्ड नहीं। प्रदाता उपयोग का समय लॉग कर सकता है। जवाब संभावित पहचान होगा।",
            "Only a GPS/EXIF-free JPEG copy of this chat’s selected plant photo goes to Pl@ntNet in Europe using your account. No other records. The provider may log request times. Results are candidates."))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(checked = loadWithResult, onCheckedChange = { loadWithResult = it })
                Text(t("साथ में Pl@ntNet की संदर्भ फ़ोटो भी लाएँ", "Also load public Pl@ntNet reference photos"))
            }
        }
    },confirmButton={TextButton(onClick={reviewedUri=null;busy=true;error=false;result=null;onCandidate(null);scope.launch{
        try{result=PlantNetLookup.lookupConfirmed(context,id,scan.revision,uri)}catch(c:CancellationException){throw c}catch(_:Exception){error=true}finally{busy=false}
    }}){Text(t("अनुमति देकर पहचानें","Allow this photo"))}},dismissButton={TextButton(onClick={reviewedUri=null}){Text(t("स्थानीय रखें","Keep local"))}})}
    zoom?.let{named-> val ref = named.photo; Dialog(onDismissRequest={zoom=null}){Surface{
        Column(Modifier.padding(16.dp)){thumbnails[ref.url]?.let{AsyncImage(model=it,contentDescription=ref.citation,modifier=Modifier.fillMaxWidth().height(300.dp),contentScale=ContentScale.Fit)}
            Text(referenceLabel(named.species, hi));Text(ref.citation);TextButton(onClick={zoom=null}){Text(t("बंद करें","Close"))}}
    }}}
}
