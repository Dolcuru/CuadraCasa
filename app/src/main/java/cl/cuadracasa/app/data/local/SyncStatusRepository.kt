package cl.cuadracasa.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Expone el estado de sincronización directamente respaldado por DataStore
 * (sin StateFlow en memoria) para sobrevivir a la muerte del proceso.
 */
@Singleton
class SyncStatusRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private val syncStatusKey = stringPreferencesKey("sync_status_state")

    val syncStatus: Flow<SyncStatus> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> SyncStatus.fromStoredValue(prefs[syncStatusKey]) }
        .distinctUntilChanged()

    suspend fun setSyncStatus(status: SyncStatus) {
        dataStore.edit { prefs ->
            prefs[syncStatusKey] = status.name
        }
    }
}
