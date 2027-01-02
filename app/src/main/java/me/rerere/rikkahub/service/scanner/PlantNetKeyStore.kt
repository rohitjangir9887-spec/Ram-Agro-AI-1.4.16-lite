package me.rerere.rikkahub.service.scanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.datastore.SecureStore
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
internal object PlantNetKeyStore:KoinComponent {
    private const val SLOT="plantnet_api_key_v1"
    private val store:SecureStore by inject()
    fun valid(key:String)=key.length in 8..256 && key.all { it.code in 33..126 }
    suspend fun configured()=withContext(Dispatchers.IO){ store.hasSecret(SLOT) }
    suspend fun save(value:String)=withContext(Dispatchers.IO){ val key=value.trim(); require(valid(key)); store.putSecret(SLOT,key) }
    suspend fun remove()=withContext(Dispatchers.IO){ store.removeSecret(SLOT) }
    suspend fun key()=withContext(Dispatchers.IO){ store.getSecret(SLOT)?.takeIf(::valid) }
}
