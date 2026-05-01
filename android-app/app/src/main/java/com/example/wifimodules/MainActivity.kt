package com.example.wifimodules

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.wifimodules.databinding.ActivityMainBinding
import com.google.android.material.switchmaterial.SwitchMaterial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

/**
 * Single-Activity app that loads/unloads Wi-Fi kernel module sets via root (`su`).
 *
 * Three mutually exclusive switches (radio-button behaviour):
 *   - Main Modules     -> Set A
 *   - Backport Modules -> Set B
 *   - Unload All       -> NONE
 *
 * All .ko files live in [MODULES_DIR]. `insmod` uses absolute paths; `rmmod`
 * uses the module name without the ".ko" extension.
 */
class MainActivity : AppCompatActivity() {

    // ---------------------------------------------------------------------
    // Configuration
    // ---------------------------------------------------------------------
    companion object {
        /** Directory where every .ko file lives. Change here to relocate. */
        const val MODULES_DIR = "/vendor/lib/modules/"
    }

    // ---------------------------------------------------------------------
    // Active set tracker
    // ---------------------------------------------------------------------
    private enum class ActiveSet { NONE, SET_A, SET_B }

    private var activeSet: ActiveSet = ActiveSet.NONE
    private var busy: Boolean = false

    private lateinit var binding: ActivityMainBinding

    // ---------------------------------------------------------------------
    // Module lists (exact order matters – see problem statement)
    // ---------------------------------------------------------------------
    private val setA: List<String> = listOf(
        "ath10k_core.ko", "mac80211.ko",   "rtw_8812a.ko",  "rtw_8821c.ko",  "rtw_8822cs.ko",
        "ath10k_usb.ko",  "rtw_8703b.ko",  "rtw_8812au.ko", "rtw_8821cs.ko", "rtw_8822cu.ko",
        "ath9k_common.ko","rtw_8723cs.ko", "rtw_8814ae.ko", "rtw_8821cu.ko", "rtw_88xxa.ko",
        "ath9k_htc.ko",   "rtw_8723de.ko", "rtw_8814a.ko",  "rtw_8822be.ko", "rtw_core.ko",
        "ath9k_hw.ko",    "rtw_8723d.ko",  "rtw_8814au.ko", "rtw_8822b.ko",  "rtw_pci.ko",
        "ath9k.ko",       "rtw_8723ds.ko", "rtw_8821ae.ko", "rtw_8822bs.ko", "rtw_sdio.ko",
        "ath.ko",         "rtw_8723du.ko", "rtw_8821a.ko",  "rtw_8822bu.ko", "rtw_usb.ko",
        "br0k3n_memk.ko", "rtw_8723x.ko",  "rtw_8821au.ko", "rtw_8822ce.ko", "slcan.ko",
        "cfg80211.ko",    "rtw_8812ae.ko", "rtw_8821ce.ko", "rtw_8822c.ko"
    )

    private val setB: List<String> = listOf(
        "ar5523.ko",                  "ath10k_core.ko",         "ath10k_pci.ko",
        "ath10k_sdio.ko",             "ath10k_usb.ko",          "ath5k.ko",
        "ath6kl_core.ko",             "ath6kl_sdio.ko",         "ath6kl_usb.ko",
        "ath9k_common.ko",            "ath9k_htc.ko",           "ath9k_hw.ko",
        "ath9k.ko",                   "ath.ko",                 "btcoexist.ko",
        "carl9170.ko",                "cfg80211.ko",            "compat.ko",
        "mac80211.ko",                "mhi.ko",                 "mt7601u.ko",
        "mt7603e.ko",                 "mt7615-common.ko",       "mt7615e.ko",
        "mt7663s.ko",                 "mt7663u.ko",             "mt7663-usb-sdio-common.ko",
        "mt76-connac-lib.ko",         "mt76.ko",                "mt76-sdio.ko",
        "mt76-usb.ko",                "mt76x02-lib.ko",         "mt76x02-usb.ko",
        "mt76x0-common.ko",           "mt76x0e.ko",             "mt76x0u.ko",
        "mt76x2-common.ko",           "mt76x2e.ko",             "mt76x2u.ko",
        "mt7921-common.ko",           "mt7921e.ko",             "mt7921s.ko",
        "mt7921u.ko",                 "qrtr.ko",                "qrtr-mhi.ko",
        "rt2500usb.ko",               "rt2800lib.ko",           "rt2800usb.ko",
        "rt2x00lib.ko",               "rt2x00usb.ko",           "rtl8188ee.ko",
        "rtl8192c-common.ko",         "rtl8192ce.ko",           "rtl8192cu.ko",
        "rtl8192de.ko",               "rtl8192ee.ko",           "rtl8192se.ko",
        "rtl8723ae.ko",               "rtl8723be.ko",           "rtl8723-common.ko",
        "rtl8821ae.ko",               "rtl8xxxu.ko",            "rtl_pci.ko",
        "rtl_usb.ko",                 "rtlwifi.ko",             "wcn36xx.ko",
        "wil6210.ko"
    )

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        attachSwitchListeners()

        // Verify root availability on startup
        lifecycleScope.launch {
            val hasRoot = withContext(Dispatchers.IO) { isRootAvailable() }
            if (!hasRoot) showRootMissingDialog()
        }
    }

    // ---------------------------------------------------------------------
    // UI helpers
    // ---------------------------------------------------------------------
    private fun attachSwitchListeners() {
        binding.switchMain.setOnCheckedChangeListener { _, isChecked ->
            onSwitchToggled(ActiveSet.SET_A, isChecked)
        }
        binding.switchBackport.setOnCheckedChangeListener { _, isChecked ->
            onSwitchToggled(ActiveSet.SET_B, isChecked)
        }
        binding.switchUnload.setOnCheckedChangeListener { _, isChecked ->
            onSwitchToggled(ActiveSet.NONE, isChecked)
        }
    }

    /**
     * Programmatically set the three switches without re-entering the listener.
     * Disables listeners, updates state, then re-attaches listeners.
     */
    private fun setSwitchesSilently(main: Boolean, backport: Boolean, unload: Boolean) {
        binding.switchMain.setOnCheckedChangeListener(null)
        binding.switchBackport.setOnCheckedChangeListener(null)
        binding.switchUnload.setOnCheckedChangeListener(null)

        binding.switchMain.isChecked = main
        binding.switchBackport.isChecked = backport
        binding.switchUnload.isChecked = unload

        attachSwitchListeners()
    }

    private fun setSwitchesEnabled(enabled: Boolean) {
        binding.switchMain.isEnabled = enabled
        binding.switchBackport.isEnabled = enabled
        binding.switchUnload.isEnabled = enabled
    }

    private fun syncSwitchesToActiveSet() {
        setSwitchesSilently(
            main = activeSet == ActiveSet.SET_A,
            backport = activeSet == ActiveSet.SET_B,
            unload = false // "Unload All" is a momentary action, never stays on
        )
    }

    private fun showRootMissingDialog() {
        setSwitchesEnabled(false)
        AlertDialog.Builder(this)
            .setTitle(R.string.root_required_title)
            .setMessage(R.string.root_required_message)
            .setPositiveButton(R.string.ok, null)
            .setCancelable(false)
            .show()
    }

    private fun showProgress(show: Boolean, status: String? = null) {
        binding.progressBar.visibility = if (show) View.VISIBLE else View.GONE
        binding.statusText.text = status ?: ""
        setSwitchesEnabled(!show)
    }

    // ---------------------------------------------------------------------
    // Switch toggle handling
    // ---------------------------------------------------------------------
    private fun onSwitchToggled(target: ActiveSet, isChecked: Boolean) {
        if (busy) {
            // Re-entry guard. Revert the visual change.
            syncSwitchesToActiveSet()
            return
        }

        if (!isChecked) {
            // User turned OFF the currently-on switch manually.
            // Treat that as "Unload All".
            runAction(ActiveSet.NONE)
            return
        }

        // If user selected the same set that is already active, just
        // re-sync the UI (turn the others off) and return – no work to do.
        if (target == activeSet) {
            syncSwitchesToActiveSet()
            return
        }

        runAction(target)
    }

    // ---------------------------------------------------------------------
    // Core action dispatcher
    // ---------------------------------------------------------------------
    private fun runAction(target: ActiveSet) {
        busy = true
        // Reflect the chosen switch visually (turn off the other two).
        setSwitchesSilently(
            main = target == ActiveSet.SET_A,
            backport = target == ActiveSet.SET_B,
            unload = target == ActiveSet.NONE
        )
        showProgress(true, "Working...")

        lifecycleScope.launch {
            val result: OpResult = withContext(Dispatchers.IO) {
                when (target) {
                    ActiveSet.SET_A -> switchToSetA()
                    ActiveSet.SET_B -> switchToSetB()
                    ActiveSet.NONE -> unloadAll()
                }
            }

            // Update active-set tracker on success
            if (result.success) {
                activeSet = target
            }

            // "Unload All" is momentary – always flip it back off
            val finalMain = activeSet == ActiveSet.SET_A
            val finalBackport = activeSet == ActiveSet.SET_B
            setSwitchesSilently(main = finalMain, backport = finalBackport, unload = false)

            showProgress(false)
            busy = false
            Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------------------
    // High-level operations (run on IO dispatcher)
    // ---------------------------------------------------------------------
    private data class OpResult(val success: Boolean, val message: String)

    /** Switch to Set A (Main Modules). */
    private fun switchToSetA(): OpResult {
        val commands = mutableListOf<String>()

        // 1. Unload whatever is currently active (reverse order)
        when (activeSet) {
            ActiveSet.SET_A -> commands += unloadCommandsFor(setA)
            ActiveSet.SET_B -> commands += unloadCommandsFor(setB)
            ActiveSet.NONE -> { /* nothing */ }
        }

        // 2. Pre-load step: rmmod mac80211 (ignore error)
        commands += "rmmod mac80211"

        // 3. Load Set A in declared order
        commands += setA.map { "insmod ${MODULES_DIR}$it" }

        val res = executeAsRoot(commands)
        val firstFailure = res.firstFailureFor(setA.map { "insmod ${MODULES_DIR}$it" })
        return if (firstFailure != null) {
            OpResult(false, "Failed to load ${moduleNameFromInsmod(firstFailure)}")
        } else {
            OpResult(true, "Main modules loaded")
        }
    }

    /** Switch to Set B (Backport Modules). */
    private fun switchToSetB(): OpResult {
        val commands = mutableListOf<String>()

        // 1. Unload whatever is currently active (reverse order)
        when (activeSet) {
            ActiveSet.SET_A -> commands += unloadCommandsFor(setA)
            ActiveSet.SET_B -> commands += unloadCommandsFor(setB)
            ActiveSet.NONE -> { /* nothing */ }
        }

        // 2. Pre-load cleanup (ignore errors)
        commands += "rmmod mac80211"
        commands += "rmmod qca6490"
        commands += "rmmod cfg80211"

        // 3. Load Set B in declared order
        commands += setB.map { "insmod ${MODULES_DIR}$it" }

        val res = executeAsRoot(commands)
        val firstFailure = res.firstFailureFor(setB.map { "insmod ${MODULES_DIR}$it" })
        return if (firstFailure != null) {
            OpResult(false, "Failed to load ${moduleNameFromInsmod(firstFailure)}")
        } else {
            OpResult(true, "Backport modules loaded")
        }
    }

    /** Unload every module from both sets (dedup, reverse of B + reverse of A). */
    private fun unloadAll(): OpResult {
        // Merged reverse order: reverse(B) then reverse(A), deduped keeping first occurrence.
        val merged = linkedSetOf<String>()
        for (m in setB.asReversed()) merged += m
        for (m in setA.asReversed()) merged += m

        val commands = merged.map { "rmmod ${stripKo(it)}" }
        executeAsRoot(commands) // "module not loaded" errors are ignored
        return OpResult(true, "All modules unloaded")
    }

    // ---------------------------------------------------------------------
    // Command helpers
    // ---------------------------------------------------------------------
    private fun unloadCommandsFor(list: List<String>): List<String> =
        list.asReversed().map { "rmmod ${stripKo(it)}" }

    private fun stripKo(fileName: String): String =
        if (fileName.endsWith(".ko")) fileName.removeSuffix(".ko") else fileName

    private fun moduleNameFromInsmod(cmd: String): String {
        // "insmod /vendor/lib/modules/ath10k_core.ko" -> "ath10k_core"
        val path = cmd.removePrefix("insmod ").trim()
        val file = path.substringAfterLast('/')
        return stripKo(file)
    }

    // ---------------------------------------------------------------------
    // Root execution
    // ---------------------------------------------------------------------
    /**
     * Result of a batch of commands. Contains the exit code and a per-command
     * failure marker list (parsed from stderr).
     */
    private data class RootResult(
        val exitCode: Int,
        val failedCommands: Set<String>
    ) {
        fun firstFailureFor(expected: List<String>): String? =
            expected.firstOrNull { it in failedCommands }
    }

    /**
     * Execute a list of shell commands through a single `su` process.
     * Each command is echoed with a marker so we can associate stderr lines
     * with the command that produced them.
     */
    private fun executeAsRoot(commands: List<String>): RootResult {
        if (commands.isEmpty()) return RootResult(0, emptySet())

        var process: Process? = null
        return try {
            process = ProcessBuilder("su").redirectErrorStream(false).start()
            val stdin = DataOutputStream(process.outputStream)

            // Tag each command so we can attribute errors.
            commands.forEachIndexed { index, cmd ->
                stdin.writeBytes("echo __CMD__${index}__ 1>&2\n")
                stdin.writeBytes("$cmd\n")
            }
            stdin.writeBytes("exit\n")
            stdin.flush()
            stdin.close()

            val stderrText = process.errorStream
                .let { BufferedReader(InputStreamReader(it)) }
                .use { it.readText() }

            val exit = process.waitFor()

            // Parse stderr: a command failed if any non-empty text appears
            // between its marker and the next marker.
            val failedIndices = mutableSetOf<Int>()
            var currentIdx: Int = -1
            val markerRegex = Regex("^__CMD__(\\d+)__$")
            stderrText.lineSequence().forEach { raw ->
                val line = raw.trim()
                val match = markerRegex.matchEntire(line)
                if (match != null) {
                    currentIdx = match.groupValues[1].toInt()
                } else if (line.isNotEmpty() && currentIdx >= 0) {
                    failedIndices += currentIdx
                }
            }
            val failedCmds = failedIndices.mapNotNull { commands.getOrNull(it) }.toSet()

            RootResult(exit, failedCmds)
        } catch (t: Throwable) {
            RootResult(-1, commands.toSet())
        } finally {
            try { process?.destroy() } catch (_: Throwable) { /* ignore */ }
        }
    }

    /** Probe whether `su` is available and grants root. */
    private fun isRootAvailable(): Boolean {
        var process: Process? = null
        return try {
            process = ProcessBuilder("su").redirectErrorStream(true).start()
            val out = DataOutputStream(process.outputStream)
            out.writeBytes("id\nexit\n")
            out.flush()
            out.close()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            val exit = process.waitFor()
            exit == 0 && text.contains("uid=0")
        } catch (_: Throwable) {
            false
        } finally {
            try { process?.destroy() } catch (_: Throwable) { /* ignore */ }
        }
    }
}
