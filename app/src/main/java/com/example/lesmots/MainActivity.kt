package com.example.lesmots

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale
import android.net.Uri
import android.view.View
import android.widget.AdapterView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog

class MainActivity : AppCompatActivity() {

    private lateinit var etFrenchWord: EditText
    private lateinit var etCue: EditText
    private lateinit var btnReview: Button
    private lateinit var btnSpell: Button
    private lateinit var btnInput: Button
    private lateinit var btnSave: Button
    private lateinit var btnUtilities: Button

    private lateinit var btnExit: Button // New button declaration
    private lateinit var spinnerTier: Spinner // New UI component

    private var tts: TextToSpeech? = null

    // --- DICTIONARY AND INDEX MANAGEMENT ---

    // Constants for SharedPreferences and the dictionary file
    private val PREFS_NAME = "LesMotsPrefs"
    private val KEY_REVIEW_INDEX_1 = "reviewIndex1" // Index for Tier 1
    private val KEY_REVIEW_INDEX_2 = "reviewIndex2" // Index for Tier 2
    private val DICTIONARY_FILENAME = "french_dictionary.txt"

    // List to hold the French Word -> Cue -> Tier triplets
    private var dictionaryList = mutableListOf<Triple<String, String, Int>>()

    // Current index for each tier
    private var currentReviewIndex1 = 0
    private var currentReviewIndex2 = 0
    private var currentSelectedTier = 1 // Default to Tier 1

    // Index of the word currently being reviewed (used for SPELL and UTILITIES)
    private var lastReviewedIndex: Int? = null

    // --- SAF Launchers ---

    private val exportDictionaryLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            performExport(uri)
        } else {
            Toast.makeText(this, "Export cancelled.", Toast.LENGTH_SHORT).show()
        }
    }

    private val importDictionaryLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            performImport(uri)
        } else {
            Toast.makeText(this, "Import cancelled.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 1. Initialize UI components
        etFrenchWord = findViewById(R.id.et_french_word)
        etCue = findViewById(R.id.et_cue)
        btnReview = findViewById(R.id.btn_review)
        btnSpell = findViewById(R.id.btn_spell)
        btnInput = findViewById(R.id.btn_input)
        btnSave = findViewById(R.id.btn_save)
        btnUtilities = findViewById(R.id.btn_utilities)
        btnExit = findViewById(R.id.btn_exit) // Initialize new button
        spinnerTier = findViewById(R.id.spinner_tier) // Initialize new component

        // 2. Setup Tier Spinner
        setupTierSpinner()

        // 3. Load the dictionary and the last saved index
        loadDictionary()
        loadReviewIndices()

        // 4. Set up button listeners
        btnInput.setOnClickListener { handleInputMode() }
        btnSave.setOnClickListener { handleSave() }
        btnReview.setOnClickListener { handleReviewMode() }
        btnSpell.setOnClickListener { handleSpellCheck() }
        btnUtilities.setOnClickListener { handleUtilities() }
        btnExit.setOnClickListener { finish() } // Add the listener for the EXIT button

        // 5. Initialize TextToSpeech
        initializeTextToSpeech()
    }

    // --- UI/Tier Management (Items [6] & [7]) ---

    private fun setupTierSpinner() {
        val tiers = arrayOf("1", "2")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, tiers)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerTier.adapter = adapter

        spinnerTier.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                // Update the currentSelectedTier based on the spinner choice
                currentSelectedTier = parent.getItemAtPosition(position).toString().toInt()
                Toast.makeText(this@MainActivity, "Review tier set to $currentSelectedTier", Toast.LENGTH_SHORT).show()
            }

            override fun onNothingSelected(parent: AdapterView<*>) {
                // Do nothing
            }
        }
        // Set the spinner to show the default tier 1
        spinnerTier.setSelection(0)
    }

    // --- Dictionary I/O (Item [1] Update) ---

    private fun loadDictionary() {
        try {
            val file = File(filesDir, DICTIONARY_FILENAME)
            if (file.exists()) {
                file.readLines().forEach { line ->
                    val parts = line.split('|')
                    if (parts.size >= 2) {
                        // Default to tier 1 if the tier is missing (for legacy data)
                        val tier = if (parts.size == 3) parts[2].toIntOrNull() ?: 1 else 1
                        dictionaryList.add(Triple(parts[0], parts[1], tier))
                    }
                }
            }
        } catch (e: FileNotFoundException) {
            // File not found, dictionaryList remains empty
        }
    }

    private fun saveDictionaryToFile() {
        try {
            val file = File(filesDir, DICTIONARY_FILENAME)
            val fileContent = dictionaryList.joinToString("\n") {
                "${it.first}|${it.second}|${it.third}"
            }
            file.writeText(fileContent)
        } catch (e: Exception) {
            Toast.makeText(this, "Error saving dictionary file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // --- Index Management (Item [8]) ---

    private fun loadReviewIndices() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        currentReviewIndex1 = prefs.getInt(KEY_REVIEW_INDEX_1, 0)
        currentReviewIndex2 = prefs.getInt(KEY_REVIEW_INDEX_2, 0)
    }

    private fun saveReviewIndices() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        with(prefs.edit()) {
            putInt(KEY_REVIEW_INDEX_1, currentReviewIndex1)
            putInt(KEY_REVIEW_INDEX_2, currentReviewIndex2)
            apply()
        }
    }

    // --- Button Handlers ---

    private fun handleInputMode() {
        etFrenchWord.text.clear()
        etCue.text.clear()
        etFrenchWord.requestFocus()
        showKeyboard(etFrenchWord)
    }

    // Handle Save (Item [2] Update)
    private fun handleSave() {
        val frenchWord = etFrenchWord.text.toString().toLowerCase(Locale.ROOT).trim()
        val cue = etCue.text.toString().trim()
        val tier = 1 // New words always default to Tier 1

        if (frenchWord.isBlank() || cue.isBlank()) {
            Toast.makeText(this, "Both French Word and Cue must be entered.", Toast.LENGTH_LONG).show()
            return
        }

        // Create the line to save (FrenchWord|Cue|Tier)
        val entry = "$frenchWord|$cue|$tier"

        // Save to the dictionary file and list
        try {
            File(filesDir, DICTIONARY_FILENAME).appendText("$entry\n")
            dictionaryList.add(Triple(frenchWord, cue, tier))
            Toast.makeText(this, "'$frenchWord' saved to Tier 1!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error saving file: ${e.message}", Toast.LENGTH_LONG).show()
        }

        hideKeyboard()
    }

    // Handle Review Mode (Item [7] Update)
    private fun handleReviewMode() {
        val filteredList = dictionaryList.filter { it.third == currentSelectedTier }

        if (filteredList.isEmpty()) {
            Toast.makeText(this, "Tier $currentSelectedTier is empty.", Toast.LENGTH_LONG).show()
            return
        }

        // Determine the correct index and update the relevant pointer
        val size = filteredList.size
        val currentIndex: Int

        if (currentSelectedTier == 1) {
            currentIndex = currentReviewIndex1 % size
            currentReviewIndex1 = (currentReviewIndex1 + 1) % size
        } else {
            currentIndex = currentReviewIndex2 % size
            currentReviewIndex2 = (currentReviewIndex2 + 1) % size
        }

        val wordTriple = filteredList[currentIndex]

        // Find the index of this word in the original full dictionary list
        lastReviewedIndex = dictionaryList.indexOfFirst { it.first == wordTriple.first && it.second == wordTriple.second }

        // Clear the French word box and display the cue
        etFrenchWord.text.clear()
        etCue.setText(wordTriple.second)

        etFrenchWord.requestFocus()
        showKeyboard(etFrenchWord)
    }

    private fun handleSpellCheck() {
        if (dictionaryList.isEmpty() || lastReviewedIndex == null) {
            Toast.makeText(this, "Press REVIEW first.", Toast.LENGTH_SHORT).show()
            return
        }

        // The expected word is based on the lastReviewedIndex
        val expectedWord = dictionaryList[lastReviewedIndex!!].first

        val userWord = etFrenchWord.text.toString().toLowerCase(Locale.ROOT).trim()

        if (userWord == expectedWord) {
            Toast.makeText(this, "Correct!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Incorrect! The correct spelling is '$expectedWord'", Toast.LENGTH_LONG).show()
        }

        speakFrenchWord(expectedWord)
    }

    // --- UTILITIES Menu (Items [3] & [4] Update) ---

    private fun handleUtilities() {
        val options = mutableListOf("Export Dictionary", "Import Dictionary")

        // Add tier-specific options only if a word has been reviewed
        if (lastReviewedIndex != null) {
            val tier = dictionaryList[lastReviewedIndex!!].third
            if (tier == 1) {
                options.add("Move to Tier 2") // Item [3]
            } else {
                options.add("Move to Tier 1") // Allow moving back
            }
            options.add("Delete word") // Item [4]
        }

        AlertDialog.Builder(this)
            .setTitle("Dictionary Utilities")
            .setItems(options.toTypedArray()) { dialog, which ->
                when (options[which]) {
                    "Export Dictionary" -> handleExport()
                    "Import Dictionary" -> handleImport()
                    "Move to Tier 2" -> handleMoveTier(2)
                    "Move to Tier 1" -> handleMoveTier(1)
                    "Delete word" -> handleDeleteWord()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // Handle Move Tier (Item [3] Logic)
    private fun handleMoveTier(newTier: Int) {
        if (lastReviewedIndex == null) return

        val oldTriple = dictionaryList[lastReviewedIndex!!]

        // Create the new entry with the updated tier
        val newTriple = Triple(oldTriple.first, oldTriple.second, newTier)

        // Update the list and save the new list to the file
        dictionaryList[lastReviewedIndex!!] = newTriple
        saveDictionaryToFile()

        // Clear the review index pointers for the affected tiers to force a re-calculation
        // This is necessary because moving a word changes the size/order of the filtered lists.
        currentReviewIndex1 = 0
        currentReviewIndex2 = 0
        saveReviewIndices()

        lastReviewedIndex = null // Invalidate the current review word
        Toast.makeText(this, "'${newTriple.first}' moved to Tier $newTier. Review indices reset.", Toast.LENGTH_LONG).show()
    }

    // Handle Delete Word (Item [4] Logic)
    private fun handleDeleteWord() {
        if (lastReviewedIndex == null) return

        val wordToDelete = dictionaryList[lastReviewedIndex!!].first

        // Remove from the list and save the new list to the file
        dictionaryList.removeAt(lastReviewedIndex!!)
        saveDictionaryToFile()

        // Clear the review index pointers for the affected tiers
        currentReviewIndex1 = 0
        currentReviewIndex2 = 0
        saveReviewIndices()

        lastReviewedIndex = null // Invalidate the current review word
        Toast.makeText(this, "'$wordToDelete' deleted from dictionary. Review indices reset.", Toast.LENGTH_LONG).show()
    }


    // --- SAF Implementation ---

    private fun handleExport() {
        exportDictionaryLauncher.launch(DICTIONARY_FILENAME)
    }

    private fun performExport(uri: Uri) {
        try {
            val sourceFile = File(filesDir, DICTIONARY_FILENAME)
            if (!sourceFile.exists()) {
                Toast.makeText(this, "No dictionary file found to export.", Toast.LENGTH_LONG).show()
                return
            }

            contentResolver.openOutputStream(uri)?.use { outputStream ->
                sourceFile.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            Toast.makeText(this, "Dictionary exported successfully!", Toast.LENGTH_LONG).show()

        } catch (e: Exception) {
            Log.e("FILE_UTIL", "Export failed: ${e.message}")
            Toast.makeText(this, "Export failed during copy: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleImport() {
        importDictionaryLauncher.launch(arrayOf("text/plain"))
    }

    private fun performImport(uri: Uri) {
        try {
            val destFile = File(filesDir, DICTIONARY_FILENAME)

            contentResolver.openInputStream(uri)?.use { inputStream ->
                destFile.outputStream().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            // Reload the dictionary data into memory after a successful import
            dictionaryList.clear()
            loadDictionary()
            loadReviewIndices()

            Toast.makeText(this, "Dictionary imported successfully and reloaded.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Log.e("FILE_UTIL", "Import failed: ${e.message}")
            Toast.makeText(this, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // --- TTS and Keyboard Management ---

    private fun initializeTextToSpeech() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale.FRENCH)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.e("TTS", "The French language is not supported or missing data.")
                }
            } else {
                Log.e("TTS", "TextToSpeech Initialization failed!")
            }
        }
    }

    private fun speakFrenchWord(word: String) {
        if (tts != null) {
            tts!!.speak(word, TextToSpeech.QUEUE_FLUSH, null, "spellCheckSpeak")
        }
    }

    private fun showKeyboard(view: EditText) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(currentFocus?.windowToken, 0)
    }

    // --- Lifecycle ---

    override fun onStop() {
        super.onStop()
        // Save the current review indices when the app is paused or closed
        saveReviewIndices()
    }

    override fun onDestroy() {
        if (tts != null) {
            tts!!.stop()
            tts!!.shutdown()
        }
        super.onDestroy()
    }
}