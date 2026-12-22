package de.frank.stacklabor.werftstudio

import android.content.Context
import android.provider.Settings
import de.frank.stacklabor.werftstudio.bruecke.JarvisStackDienst
import de.frank.stacklabor.werftstudio.data.local.StackLaborDatabase
import de.frank.stacklabor.werftstudio.data.preferences.EinstellungenStore
import de.frank.stacklabor.werftstudio.data.preferences.stackLaborEinstellungenDataStore
import de.frank.stacklabor.werftstudio.data.repository.AssetStartbestandQuelle
import de.frank.stacklabor.werftstudio.data.repository.DateiRueckfallsicherungStore
import de.frank.stacklabor.werftstudio.data.repository.RoomStackLaborRepository
import de.frank.stacklabor.werftstudio.data.repository.StackLaborRepository
import de.frank.stacklabor.werftstudio.data.tageslog.TagesLog
import de.frank.stacklabor.werftstudio.data.transfer.StackLaborJson
import de.frank.stacklabor.werftstudio.service.auth.CodexOAuthClient
import de.frank.stacklabor.werftstudio.service.auth.KeystoreCodexTokenStore
import de.frank.stacklabor.werftstudio.service.codex.CodexEvaluationService
import de.frank.stacklabor.werftstudio.service.codex.CodexGoalTextImprover
import de.frank.stacklabor.werftstudio.service.codex.CodexResponsesClient
import de.frank.stacklabor.werftstudio.service.codex.CodexSolubilityClassifier
import de.frank.stacklabor.werftstudio.service.codex.PersistedCodexEvaluator
import de.frank.stacklabor.werftstudio.service.speech.GroqTranscriber
import de.frank.stacklabor.werftstudio.service.tts.AzureTtsProvider
import de.frank.stacklabor.werftstudio.service.tts.EdgeTtsProvider
import de.frank.stacklabor.werftstudio.service.tts.GeminiKeyChoice
import de.frank.stacklabor.werftstudio.service.tts.GeminiTtsProvider
import de.frank.stacklabor.werftstudio.service.tts.TtsProviderId
import de.frank.stacklabor.werftstudio.service.tts.TtsVoices
import de.frank.stacklabor.werftstudio.service.tts.GoogleCloudTtsProvider
import de.frank.stacklabor.werftstudio.service.tts.QwenTtsProvider
import de.frank.stacklabor.werftstudio.service.tts.QwenVoiceDirectory
import de.frank.stacklabor.werftstudio.service.tts.TtsAudioCache
import de.frank.stacklabor.werftstudio.service.tts.TtsCredentials
import de.frank.stacklabor.werftstudio.service.tts.TtsEngine
import de.frank.stacklabor.werftstudio.service.tts.TtsUsageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Die Schlüssel, die der Benutzer selbst hinterlegen kann. */
data class TtsSchluessel(
    val google: String = "",
    val qwen: String = "",
    val qwenStimme: String = "",
    val groq: String = "",
    val geminiFrei: String = "",
    val geminiBezahlt: String = "",
    val geminiWahl: String = GeminiKeyChoice.FREE_THEN_PAID,
    val geminiChirpRueckfall: Boolean = false,
    val azure: String = "",
    val azureRegion: String = TtsVoices.DEFAULT_AZURE_REGION,
)

class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext
    private val appContext = applicationContext
    /** Für das Änderungssignal an Jarvis (Room-Änderungsmelder), siehe [StackLaborApplication]. */
    val database: StackLaborDatabase = StackLaborDatabase.getInstance(appContext)

    val repository: StackLaborRepository = RoomStackLaborRepository(
        database = database,
        json = StackLaborJson(),
        startbestandQuelle = AssetStartbestandQuelle(appContext),
        rueckfallsicherungStore = DateiRueckfallsicherungStore(appContext),
    )

    /** Einnahme-Protokoll: was Frank an welchem Tag genommen hat. */
    val tagesLog = TagesLog(database)

    val settings = EinstellungenStore(
        dataStore = appContext.stackLaborEinstellungenDataStore,
        systemBewegungReduziert = runCatching {
            Settings.Global.getFloat(appContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false),
    )

    val oauth = CodexOAuthClient(KeystoreCodexTokenStore(appContext))
    private val codexResponsesClient = CodexResponsesClient(oauth, kontext = appContext)
    val evaluator = PersistedCodexEvaluator(
        repository = repository,
        settings = settings,
        oauth = oauth,
        service = CodexEvaluationService(codexResponsesClient),
    )
    val goalTextImprover = CodexGoalTextImprover(settings, codexResponsesClient)
    val solubilityClassifier = CodexSolubilityClassifier(settings, codexResponsesClient)
    val groqTranscriber = GroqTranscriber()

    /**
     * Fachlogik der Jarvis-Brücke ([de.frank.stacklabor.werftstudio.bruecke.JarvisBruecke]); eine Instanz je Prozess, damit
     * ihre Schreibsperre für alle Aufrufe gilt. Legt Jarvis ein Mittel ohne Löslichkeit an, bestimmt die KI sie wie im
     * Bearbeiten-Bildschirm. Ohne Codex-Anmeldung bleibt die Vorgabe stehen.
     */
    val jarvisDienst: JarvisStackDienst by lazy {
        JarvisStackDienst(repository, tagesLog = tagesLog, dosisVariante = { settings.einstellungen.first().dosisVariante }, nachNeuemMittel = { mittel ->
            containerScope.launch {
                runCatching { solubilityClassifier.determine(mittel.name) }.onSuccess { ergebnis ->
                    repository.beobachteMittel().first()
                        .firstOrNull { it.id == mittel.id && it.name == mittel.name && it.loeslichkeit == mittel.loeslichkeit && !it.loeslichkeitKiErmittelt }
                        ?.let { repository.speichereMittel(it.copy(loeslichkeit = ergebnis, loeslichkeitKiErmittelt = true)) }
                }
            }
        })
    }

    val ttsUsage = TtsUsageStore(appContext)
    val ttsEngine: TtsEngine
    val qwenVoiceDirectory = QwenVoiceDirectory()

    /**
     * Die Schlüssel kommen ausschließlich aus den Einstellungen der App. Ist dort nichts
     * eingetragen, ist der jeweilige Anbieter nicht nutzbar.
     *
     * Die Werte werden hier gespiegelt, weil die TTS-Anbieter sie ohne Coroutine abfragen.
     */
    @Volatile private var eigeneSchluessel = TtsSchluessel()

    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Der zuletzt gelesene Stand — die Einstellungs-Oberfläche zeigt ihn an. */
    fun schluessel(): TtsSchluessel = eigeneSchluessel

    fun googleSchluesselAktiv(): String = eigeneSchluessel.google

    fun qwenSchluesselAktiv(): String = eigeneSchluessel.qwen

    fun qwenStimmeAktiv(): String = eigeneSchluessel.qwenStimme

    fun groqSchluesselAktiv(): String = eigeneSchluessel.groq

    init {
        containerScope.launch {
            settings.einstellungen.collect { gespeichert ->
                eigeneSchluessel = TtsSchluessel(
                    google = gespeichert.googleApiKey,
                    qwen = gespeichert.qwenApiKey,
                    qwenStimme = gespeichert.qwenStimmenId,
                    groq = gespeichert.groqApiKey,
                    geminiFrei = gespeichert.geminiTtsKeyFrei,
                    geminiBezahlt = gespeichert.geminiTtsKeyBezahlt,
                    geminiWahl = gespeichert.geminiTtsSchluesselWahl,
                    geminiChirpRueckfall = gespeichert.geminiTtsChirpRueckfall,
                    azure = gespeichert.azureTtsKey,
                    azureRegion = gespeichert.azureTtsRegion,
                )
            }
        }
        val credentials = object : TtsCredentials {
            override fun googleApiKey(): String? = googleSchluesselAktiv().takeIf(String::isNotBlank)
            override fun qwenApiKey(): String? = qwenSchluesselAktiv().takeIf(String::isNotBlank)
            override fun qwenVoiceId(): String? = qwenStimmeAktiv().takeIf(String::isNotBlank)
            override fun geminiFreeKey(): String? = eigeneSchluessel.geminiFrei.takeIf(String::isNotBlank)
            override fun geminiPaidKey(): String? = eigeneSchluessel.geminiBezahlt.takeIf(String::isNotBlank)
            override fun geminiKeyChoice(): String = eigeneSchluessel.geminiWahl
            override fun geminiChirpFallback(): Boolean = eigeneSchluessel.geminiChirpRueckfall
            override fun azureKey(): String? = eigeneSchluessel.azure.takeIf(String::isNotBlank)
            override fun azureRegion(): String = eigeneSchluessel.azureRegion
        }
        val cache = TtsAudioCache(appContext)
        val google = GoogleCloudTtsProvider(credentials, cache, ttsUsage)
        ttsEngine = TtsEngine(
            listOf(
                EdgeTtsProvider(cache, ttsUsage),
                google,
                QwenTtsProvider(credentials, cache, ttsUsage),
                GeminiTtsProvider(TtsProviderId.GEMINI_FLASH, GeminiTtsProvider.FLASH_MODEL, credentials, cache, ttsUsage, google),
                GeminiTtsProvider(TtsProviderId.GEMINI_LITE, GeminiTtsProvider.LITE_MODEL, credentials, cache, ttsUsage, google),
                AzureTtsProvider(credentials, cache, ttsUsage),
            ),
        )
    }
}
