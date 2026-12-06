package com.kingzcheung.xime.association

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object AssociationService {
    private const val TAG = "AssociationService"
    private const val CONTRACTIONS_FILE = "english_contractions.txt"
    private const val ENGLISH_LETTERS = "abcdefghijklmnopqrstuvwxyz"
    /** 10 万词的英文词表（tools/wordlists/build_words.py en），补常用词表里没有的词：stoichiometry、pH、DNA。 */
    private const val WORDS_FILE = "cyime-words-en-v1.txt"
    
    @Volatile private var trieEngine: TrieAssociationEngine? = null
    /** 英文补全用的缩写表（im → I'm）；读不到就不给缩写，补全照常。 */
    @Volatile private var contractions: com.kingzcheung.xime.glide.EnglishContractions? = null
    /** 英文大词表；读不到就只用常用词表。 */
    @Volatile private var lexicon: WordLexicon? = null
    @Volatile private var isInitialized = false
    private val initializationMutex = Mutex()
    
    suspend fun initialize(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (isInitialized) {
            return@withContext true
        }
        
        initializationMutex.withLock {
            if (isInitialized) return@withLock true

            try {
                val engine = TrieAssociationEngine.getInstance()
                val trieInit = engine.initialize(context)
                if (trieInit) trieEngine = engine
                if (trieInit) contractions = runCatching {
                    context.assets.open(CONTRACTIONS_FILE).bufferedReader()
                        .useLines { com.kingzcheung.xime.glide.EnglishContractions(it.toList().asSequence()) }
                }.getOrNull()
                if (trieInit) lexicon = runCatching {
                    context.assets.open(WORDS_FILE).bufferedReader().useLines { lines ->
                        WordLexicon(lines.map(String::trim)
                            .filter { it.isNotEmpty() && !WordBigramPredictor.isProfaneEnglishWord(it) }.toList())
                    }
                }.onFailure { Log.w(TAG, "English word list could not load", it) }.getOrNull()
                isInitialized = trieInit
                Log.i(TAG, "Association service initialized: trie=$trieInit")
                trieInit
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize association service", e)
                false
            }
        }
    }
    
    suspend fun getAssociations(
        context: Context,
        inputText: String,
        isAsciiMode: Boolean,
        topK: Int = 5
    ): List<String> = withContext(Dispatchers.Default) {
        if (inputText.isEmpty()) {
            return@withContext emptyList()
        }
        
        try {
            if (isAsciiMode) {
                getEnglishAssociations(context, inputText, topK)
            } else {
                getChineseAssociations(context, inputText, topK).map { it.text }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get associations", e)
            emptyList()
        }
    }
    
    internal suspend fun getEnglishKeyboardWords(
        context: Context, prefix: String, topK: Int, completeWords: Boolean = true, englishOptions: Boolean = true,
    ): List<String> = withContext(Dispatchers.Default) {
        if (prefix.isEmpty()) emptyList() else getEnglishAssociations(context, prefix, topK, completeWords, englishOptions)
    }

    private suspend fun getEnglishAssociations(
        context: Context,
        prefix: String,
        topK: Int,
        completeWords: Boolean = true,
        englishOptions: Boolean = true,
    ): List<String> {
        // Load the English dictionary on its first request, shared by concurrent keystrokes.
        if (topK <= 0) return emptyList()
        val capitalI = englishOptions && prefix == "i" && englishOption(context,
            com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY)
        val spell = englishOptions && prefix.length >= 3 && prefix.all { it in 'a'..'z' || it in 'A'..'Z' } &&
            englishOption(context, com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY)
        if (!completeWords && !spell) return if (capitalI) listOf("I") else emptyList()
        // 打了撇号（what'、don'）：词表里没有撇号，补全从缩写表里找对得上的（what's、don't）。
        if (ApostropheCompletion.APOSTROPHE in prefix) {
            if (!initialize(context)) return emptyList()
            val table = contractions ?: return emptyList()
            return EnglishContractionCompletion.withApostrophe(prefix, table.forms(), topK)
        }
        val scored = if (initialize(context)) trieEngine?.predict(prefix, topK).orEmpty().map { it.text }
            else emptyList()
        val imported = withContext(Dispatchers.IO) {
            try {
                com.kingzcheung.xime.settings.CellDictionaryManager.store(context).englishCompletions(prefix, topK)
            } catch (e: java.io.IOException) {
                Log.w(TAG, "Cannot read imported English words", e)
                emptyList()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Invalid imported dictionary state", e)
                emptyList()
            }
        }
        // 「拼错时给正确的词」（默认关）：词表和导入词库都补全不出任何词时（打的也就不是词），
        // 给只差一处的常用词：teh → the、helo → hello（[TypoCorrection]）。
        val hasPrefix = scored.isNotEmpty() || imported.isNotEmpty()
        if (!completeWords && hasPrefix) return emptyList()
        // DK：常用词表排前，10 万词大词表补后面：打 stoi 也能出 stoichiometry。第二个字母起有大写的词整词打出时排第一
        // （ph → pH、dna → DNA）。大词表也只在开了拼错纠正、常用词表补不出时才纠正。
        val more = if (completeWords) lexicon?.complete(prefix, topK, correct = spell && !hasPrefix).orEmpty() else emptyList()
        val bundled = if (hasPrefix || more.isNotEmpty())
            (more.filter { it.equals(prefix, ignoreCase = true) && it.drop(1).any(Char::isUpperCase) } + scored + more)
                .distinctBy { it.lowercase() }.take(topK)
            else if (!spell) scored else trieEngine?.let { engine ->
                TypoCorrection.corrections(prefix.lowercase(), ENGLISH_LETTERS, completes = false, limit = minOf(topK, TypoCorrection.LIMIT), rank = engine::rankOf)
                    .map { WordLexicon.cased(it, prefix) }
            }.orEmpty()
        val merged = if (imported.isEmpty()) bundled else
            (bundled.take(1) + imported + bundled.drop(1)).distinctBy { it.lowercase() }.take(topK)
        // DK：自己打过的特殊大小写词（HCl、NaOH）：整词打出时排第一，打了开头时排第二（上游只在 Rime 方案里给）。
        val remembered = if (!completeWords) emptyList() else runCatching {
            com.kingzcheung.xime.settings.EnglishWordMemory.mixedCaseCompletions(
                com.kingzcheung.xime.settings.SchemaManager.getRimeDir(context), prefix)
        }.getOrDefault(emptyList())
        val (exact, started) = remembered.partition { it.equals(prefix, ignoreCase = true) }
        val words = if (remembered.isEmpty()) merged
            else (exact + merged.take(1) + started + merged.drop(1)).distinctBy { it.lowercase() }.take(topK)
        val table = contractions
        val completed = if (table == null || !completeWords) words else EnglishContractionCompletion.apply(prefix, words, topK) { word ->
            table.display(word).takeIf { it != word } ?: table.offer(word)
        }
        // 「单独的 i 改成 I」（默认关）：只打了一个小写 i 时 I 排第一，不再另给小写 i。
        return if (capitalI)
            (listOf("I") + completed).distinctBy { it.lowercase() }.take(topK)
        else completed
    }

    /** 英文补全的开关，默认关；读不到设置（测试里的空 Context）也当关。 */
    private fun englishOption(context: Context, key: String): Boolean = runCatching {
        com.kingzcheung.xime.settings.SettingsPreferences.getPrefsPublic(context).getBoolean(key, false)
    }.getOrDefault(false)
    
    private suspend fun getChineseAssociations(
        context: Context,
        inputText: String,
        topK: Int
    ): List<AssociationCandidate> = withContext(Dispatchers.Default) {
        try {
            if (!AssociationManager.isInitialized()) {
                val initSuccess = withContext(Dispatchers.IO) {
                    AssociationManager.initialize(context)
                }
                if (!initSuccess) {
                    Log.e(TAG, "AssociationManager initialization failed")
                    return@withContext emptyList()
                }
            }
            
            val candidates = AssociationManager.predict(inputText, topK)
            
            candidates
        } catch (e: Exception) {
            Log.e(TAG, "Chinese associations failed", e)
            emptyList()
        }
    }
    
    fun isInitialized(): Boolean = isInitialized
    
    fun isTrieInitialized(): Boolean = trieEngine?.isInitialized() ?: false
    
    fun release() {
        trieEngine?.release()
        trieEngine = null
        contractions = null
        lexicon = null
        isInitialized = false
    }
}
