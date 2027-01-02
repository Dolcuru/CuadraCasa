package cl.cuadracasa.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import cl.cuadracasa.app.data.analytics.AnalyticsBackend
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.analytics.FirebaseAnalyticsBackend
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BillSplitDao
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.CuadraCasaMigrations
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.remote.HttpClientTransport
import cl.cuadracasa.app.data.remote.UrlConnectionHttpTransport
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.serialization.json.Json

private val Context.cuadraCasaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cuadracasa_preferences",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideHttpClientTransport(impl: UrlConnectionHttpTransport): HttpClientTransport = impl

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.cuadraCasaDataStore

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CuadraCasaDatabase =
        Room.databaseBuilder(
            context,
            CuadraCasaDatabase::class.java,
            "cuadracasa.db"
        )
            .addMigrations(
                CuadraCasaMigrations.MIGRATION_1_2,
                CuadraCasaMigrations.MIGRATION_2_3,
                CuadraCasaMigrations.MIGRATION_3_4,
                CuadraCasaMigrations.MIGRATION_4_5,
                CuadraCasaMigrations.MIGRATION_5_6,
                CuadraCasaMigrations.MIGRATION_6_7
            )
            .build()

    @Provides
    fun providePendingMovimientoDao(db: CuadraCasaDatabase): PendingMovimientoDao =
        db.pendingMovimientoDao()

    @Provides
    fun provideBankSuggestionDao(db: CuadraCasaDatabase): BankSuggestionDao = db.bankSuggestionDao()

    @Provides
    fun provideRecurringExpenseDao(db: CuadraCasaDatabase): RecurringExpenseDao =
        db.recurringExpenseDao()

    @Provides
    fun provideBillSplitDao(db: CuadraCasaDatabase): BillSplitDao = db.billSplitDao()

    @Provides
    @Singleton
    fun provideAnalyticsBackend(@ApplicationContext context: Context): AnalyticsBackend =
        FirebaseAnalyticsBackend(context)

    @Provides
    @Singleton
    fun provideAnalyticsTracker(backend: AnalyticsBackend): AnalyticsTracker =
        AnalyticsTracker(backend = backend, initialCollectionEnabled = false)
}
