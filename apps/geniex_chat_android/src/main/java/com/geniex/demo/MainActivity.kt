// ---------------------------------------------------------------------
// Copyright (c) 2026 Qualcomm Technologies, Inc. and/or its subsidiaries.
// SPDX-License-Identifier: BSD-3-Clause
// ---------------------------------------------------------------------
package com.geniex.demo

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import com.geniex.demo.medical.MedicalLibrary
import com.geniex.demo.medical.MedicalEvidence
import com.geniex.demo.medical.MedicalChatHistory
import com.geniex.demo.medical.MedicalConversation
import com.geniex.demo.medical.MedicalAgent
import com.geniex.demo.medical.MedicalIntelligence
import com.geniex.demo.medical.MedicalSynthesis
import com.geniex.demo.medical.MedicalRegression
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.SimpleAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnNextLayout
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.geniex.demo.bean.ModelData
import com.geniex.demo.bean.getSupportPluginIds
import com.geniex.demo.databinding.ActivityMainBinding
import com.geniex.demo.databinding.DialogSelectPluginIdBinding
import com.geniex.demo.listeners.CustomDialogInterface
import com.geniex.demo.diagnostics.DiagnosticsActivity
import com.geniex.demo.diagnostics.DiagnosticsLogger
import com.geniex.demo.model.AppPreferences
import com.geniex.demo.model.ModelCatalog
import com.geniex.demo.model.ModelDownloadCoordinator
import com.geniex.demo.model.ModelDownloadService
import com.geniex.demo.model.ModelPathResolver
import com.geniex.demo.model.ModelManagementActivity
import com.geniex.demo.server.InferenceBridge
import com.geniex.demo.storage.WorkingDirectoryManager
import com.geniex.demo.utils.GgufVisionConfig
import com.geniex.demo.utils.GgufVisionReader
import com.geniex.demo.utils.inflate
import com.geniex.sdk.GenieXSdk
import com.geniex.sdk.LlmWrapper
import com.geniex.sdk.VlmWrapper
import com.geniex.sdk.bean.ComputeUnitValue
import com.geniex.sdk.bean.LlmCreateInput
import com.geniex.sdk.bean.ModelConfig
import com.geniex.sdk.bean.VlmCreateInput
import com.gyf.immersionbar.ktx.immersionBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val binding: ActivityMainBinding by inflate()
    private val medicalLibrary by lazy { MedicalLibrary(applicationContext) }
    private var medicalState: MedicalConversation.State? = null
    @Volatile private var medicalImporting = false
    @Volatile private var medicalStopRequested = false
    private val medicalChatHistory = MedicalChatHistory()
    private data class PendingExport(val text: String, val clearAfterSave: Boolean, val regression: Boolean = false)
    private var pendingExport: PendingExport? = null
    private var medicalExporting = false
    private var lastRegressionReport: String? = null
    private val regressionReportFile by lazy { android.util.AtomicFile(File(noBackupFilesDir, "medical_regression_last.txt")) }
    private var regressionDialog: AlertDialog? = null
    private var modelLoadJob: Job? = null
    private lateinit var llDownloading: LinearLayout
    private lateinit var tvDownloadProgress: TextView
    private lateinit var pbDownloading: ProgressBar
    private lateinit var spModelList: Spinner
    private lateinit var btnDownload: Button
    private lateinit var btnLoadModel: Button
    private lateinit var btnUnloadModel: Button
    private lateinit var btnStop: Button
    private lateinit var etInput: EditText
    private lateinit var btnSend: Button
    private lateinit var btnClearHistory: Button
    private lateinit var btnSaveHistory: Button
    private lateinit var btnAttachText: Button
    private lateinit var tvSelectedModel: TextView
    private lateinit var tvSelectedModelStatus: TextView
    private lateinit var tvServerStatusCompact: TextView
    private lateinit var btnModels: Button
    private lateinit var btnServer: Button
    private lateinit var btnDiagnostics: Button
    private lateinit var llModelPanelContent: LinearLayout
    private lateinit var btnSettingsMenu: View

    private lateinit var adapter: ChatAdapter

    private lateinit var llLoading: LinearLayout
    private lateinit var vTip: View

    private lateinit var llmWrapper: LlmWrapper
    private lateinit var vlmWrapper: VlmWrapper
    private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var modelList: List<ModelData> = emptyList()
    private var selectModelId = ""

    @Volatile private var isLoadLlmModel = false
    @Volatile private var isLoadVlmModel = false

    /**
     * Vision geometry of the currently loaded VLM, read from its mmproj GGUF.
     * Null for LLM-only models, and when the mmproj declares nothing usable —
     * image preprocessing then falls back to [FALLBACK_VLM_IMAGE_SIZE].
     */
    @Volatile private var vlmVisionConfig: GgufVisionConfig? = null

    private var enableThinking = false
    @Volatile private var isGenerating = false

    private val messages = arrayListOf<Message>()
    private var loadingMessageIndex: Int = -1
    private var chatAutoFollowEnabled = true
    private var chatUserDragging = false
    private var chatBottomScrollPending = false
    @Volatile private var sdkReady = false
    private var uiReady = false
    @Volatile private var nativeRuntimeWasUsed = false
    private var startupModelRestoreAttempted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The native model manager reads GENIEX_DATADIR on first use. Never
        // initialize GenieX until the persistent workspace has been applied.
        if (!WorkingDirectoryManager.applyConfigured(this)) {
            startActivity(Intent(this, StartupActivity::class.java))
            finish()
            return
        }
        immersionBar {
            statusBarColorInt(getColor(R.color.bg_normal))
            statusBarDarkFont(true)
        }
        // Build the UI before initializing GenieX. The SDK init callback may
        // complete synchronously, so any callback that touches views must not
        // run before lateinit view fields are assigned.
        AppPreferences.consumeResumeServerAfterRestart(this)
        parseModelList()
        initView()
        uiReady = true
        setListeners()
        observeModelDownload()
        initGenieXSdk()
        showInterruptedLoadWarning()
        if (sdkReady) {
            maybeRestoreStartupModel()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::spModelList.isInitialized && modelList.isNotEmpty()) {
            syncSelectedModelFromPreferences()
            refreshSelectedModelUi()
            refreshServerStatusUi()
        }
    }

    private fun resetLoadState() {
        isLoadLlmModel = false
        isLoadVlmModel = false
        // Stale geometry would size preprocessing for the previous model.
        vlmVisionConfig = null
    }

    private fun initView() {
        adapter = ChatAdapter(messages) { command ->
            if (!isGenerating && !medicalImporting && !medicalExporting && modelLoadJob?.isActive != true) {
                etInput.setText(command)
                sendMedicalQuestion()
            }
        }
        binding.rvChat.adapter = adapter
        binding.rvChat.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    when (newState) {
                        RecyclerView.SCROLL_STATE_DRAGGING -> chatUserDragging = true
                        RecyclerView.SCROLL_STATE_IDLE -> {
                            if (chatUserDragging) {
                                chatAutoFollowEnabled = isChatNearBottom()
                            }
                            chatUserDragging = false
                        }
                    }
                }

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    // Only a gesture is allowed to opt out of auto-follow. Programmatic
                    // scrolling during streaming must not accidentally disable itself.
                    if (chatUserDragging) {
                        chatAutoFollowEnabled = isChatNearBottom()
                    }
                }
            },
        )

        llDownloading = findViewById(R.id.ll_downloading)
        tvDownloadProgress = findViewById(R.id.tv_download_progress)
        pbDownloading = findViewById(R.id.pb_downloading)
        spModelList = findViewById(R.id.sp_model_list)
        spModelList.adapter =
            object : SimpleAdapter(
                this,
                modelList.map {
                    val map = mutableMapOf<String, String>()
                    map["displayName"] = it.displayName
                    map
                },
                R.layout.item_model,
                arrayOf("displayName"),
                intArrayOf(R.id.tv_model_id),
            ) {
            }
        spModelList.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    selectModelId = modelList[position].id

                    messages.clear()
                    adapter.notifyDataSetChanged()
                    binding.rvChat.scrollTo(0, 0)
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {
                    selectModelId = ""
                }
            }
        btnDownload = findViewById(R.id.btn_download)
        btnLoadModel = findViewById(R.id.btn_load_model)
        btnUnloadModel = findViewById(R.id.btn_unload_model)
        btnStop = findViewById(R.id.btn_stop)
        etInput = findViewById(R.id.et_input)
        btnAttachText = findViewById(R.id.btn_attach_text)
        tvSelectedModel = findViewById(R.id.tv_selected_model)
        tvSelectedModelStatus = findViewById(R.id.tv_selected_model_status)
        tvServerStatusCompact = findViewById(R.id.tv_server_status_compact)
        btnModels = findViewById(R.id.btn_models)
        btnServer = findViewById(R.id.btn_server)
        btnDiagnostics = findViewById(R.id.btn_diagnostics)
        llModelPanelContent = findViewById(R.id.ll_model_panel_content)
        btnSettingsMenu = findViewById(R.id.btn_settings_menu)
        // The former model-control card is intentionally gone. Keep the hidden
        // compatibility controls for the existing load/unload implementation,
        // while all navigation is surfaced through the gear menu.
        llModelPanelContent.visibility = View.GONE

        btnSend = findViewById(R.id.btn_send)
        btnSend.isEnabled = false
        btnAttachText.text = "Medical library"
        etInput.hint = "Ask a medical question…"
        etInput.doAfterTextChanged { refreshSendButtonState() }
        btnClearHistory = findViewById(R.id.btn_clear_history)
        btnSaveHistory = findViewById(R.id.btn_save_history)
        llLoading = findViewById(R.id.ll_loading)
        vTip = findViewById<View>(R.id.v_tip)
        // All views used by state refresh helpers must be bound before any
        // refresh method runs. Some of these helpers call each other.
        syncSelectedModelFromPreferences()
        refreshSelectedModelUi()
        refreshServerStatusUi()

        findViewById<View>(R.id.v_tip).setOnClickListener {
            Toast.makeText(this, "Model operation in progress…", Toast.LENGTH_SHORT).show()
        }
    }


    private fun syncSelectedModelFromPreferences() {
        if (modelList.isEmpty()) return
        val preferred = AppPreferences.getSelectedModelId(this)
        val index = modelList.indexOfFirst { it.id == preferred }.let { if (it >= 0) it else 0 }
        if (preferred != modelList[index].id) AppPreferences.setSelectedModelId(this, modelList[index].id)
        if (spModelList.selectedItemPosition != index) spModelList.setSelection(index)
        selectModelId = modelList[index].id
    }

    private fun refreshSelectedModelUi() {
        // This method is called from asynchronous SDK/model-manager callbacks.
        // Never touch lateinit views until the Activity UI is fully bound.
        if (!uiReady ||
            !::tvSelectedModel.isInitialized ||
            !::tvSelectedModelStatus.isInitialized ||
            !::btnLoadModel.isInitialized ||
            !::btnUnloadModel.isInitialized ||
            !::btnStop.isInitialized
        ) {
            return
        }
        val model = modelList.firstOrNull { it.id == selectModelId }
        if (model == null) {
            tvSelectedModel.text = "No model selected"
            tvSelectedModelStatus.text = "Open Models to choose a model"
            return
        }
        tvSelectedModel.text = model.displayName
        modelScope.launch {
            val available = runCatching { isModelDownloaded(model) }.getOrDefault(false)
            runOnUiThread {
                val active = InferenceBridge.activeModelId == model.id
                val anyModelLoaded = hasLoadedModel()
                // These controls are hidden compatibility actions now; the Models
                // screen is the visible load/unload surface.
                btnLoadModel.visibility = View.GONE
                btnLoadModel.isEnabled = available
                btnLoadModel.text = if (available) "Load model" else "Download in Models"
                btnUnloadModel.visibility = View.GONE
                btnStop.visibility = if (anyModelLoaded && isGenerating) View.VISIBLE else View.GONE
                val activeCompute = InferenceBridge.requestedComputeUnit?.uppercase() ?: model.computeSummary
                val canChangeCompute = active && model.getSupportPluginIds().size > 1
                tvSelectedModelStatus.text = when {
                    canChangeCompute -> "Active • $activeCompute • ${InferenceBridge.contextWindowTokens} ctx • tap to change compute"
                    active -> "Active • $activeCompute • ${InferenceBridge.contextWindowTokens} ctx"
                    anyModelLoaded -> "Ready to switch • ${model.computeSummary}"
                    available -> "Ready to load • ${model.computeSummary}"
                    else -> "Not downloaded • ${model.computeSummary}"
                }
                tvSelectedModelStatus.isClickable = canChangeCompute
                tvSelectedModelStatus.isFocusable = canChangeCompute
                tvSelectedModelStatus.contentDescription = if (canChangeCompute) {
                    "Active on $activeCompute. Tap to change compute unit."
                } else {
                    tvSelectedModelStatus.text
                }
            }
        }
    }

    private fun refreshServerStatusUi() {
        tvServerStatusCompact.text = "Offline medical library • API disabled"
    }

    private fun showInterruptedLoadWarning() {
        if (!DiagnosticsLogger.wasModelLoadInterrupted()) return
        val details = DiagnosticsLogger.interruptedModelDetails().ifBlank { "Unknown model" }
        AlertDialog.Builder(this)
            .setTitle("Previous model load did not complete")
            .setMessage("The previous app process ended while loading a model.\n\n$details\n\nDiagnostics were preserved for troubleshooting.")
            .setNegativeButton("Dismiss") { _, _ ->
                DiagnosticsLogger.acknowledgeInterruptedModelLoad()
            }
            .setPositiveButton("Diagnostics") { _, _ ->
                DiagnosticsLogger.acknowledgeInterruptedModelLoad()
                startActivity(Intent(this, DiagnosticsActivity::class.java))
            }
            .setOnCancelListener { DiagnosticsLogger.acknowledgeInterruptedModelLoad() }
            .show()
    }

    private fun parseModelList() {
        try {
            modelList = ModelCatalog.load(this)
        } catch (e: Exception) {
            modelList = emptyList()
            Log.e(TAG, "parseModelList: $e")
            DiagnosticsLogger.log("ERROR", TAG, "model catalog parse failed", e)
        }
    }

    /**
     * Step 1. initGenieXSdk environment
     */
    private fun initGenieXSdk() {
        GenieXSdk.getInstance().init(
            this,
            object : GenieXSdk.InitCallback {
                override fun onSuccess() {
                    sdkReady = true
                    WorkingDirectoryManager.markMainLaunchHealthy(this@MainActivity)
                    DiagnosticsLogger.log("INFO", TAG, "GenieX SDK initialized")
                    runOnUiThread {
                        // Re-query the configured persistent cache now that the
                        // model manager is initialized; this discovers models
                        // left in the workspace by a previous installation.
                        if (uiReady) {
                            refreshSelectedModelUi()
                            maybeRestoreStartupModel()
                        }
                    }
                }

                override fun onFailure(reason: String) {
                    Log.e(TAG, "GenieXSdk init failed: $reason")
                    DiagnosticsLogger.log("ERROR", TAG, "GenieX SDK init failed: $reason")
                    WorkingDirectoryManager.recordWorkspaceError(this@MainActivity, "GenieX initialization failed: $reason")
                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            "GenieX could not initialize this workspace. Returning to workspace setup.",
                            Toast.LENGTH_LONG,
                        ).show()
                        startActivity(Intent(this@MainActivity, StartupActivity::class.java))
                        finish()
                    }
                }
            },
        )
    }

    private fun onLoadModelSuccess(tip: String) {
        nativeRuntimeWasUsed = true
        AppPreferences.consumeResumeServerAfterRestart(this)
        updateUiForLoadedModel(tip)
    }

    private fun updateUiForLoadedModel(toast: String? = null) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            toast?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show() }
            btnUnloadModel.visibility = View.VISIBLE
            llLoading.visibility = View.INVISIBLE
            btnStop.visibility = if (isGenerating) View.VISIBLE else View.GONE
            refreshSendButtonState()
            refreshSelectedModelUi()
            refreshServerStatusUi()
        }
    }

    private fun onLoadModelFailed(tip: String) {
        runOnUiThread {
            vTip.visibility = View.GONE
            Toast.makeText(this@MainActivity, tip, Toast.LENGTH_SHORT).show()
            // change UI
            btnUnloadModel.visibility = View.GONE
            llLoading.visibility = View.INVISIBLE
            refreshSelectedModelUi()
        }
        DiagnosticsLogger.markModelLoadFailed(tip)
    }

    private fun hasLoadedModel(): Boolean = isLoadLlmModel || isLoadVlmModel

    /**
     * Send is enabled only when (a) a model is loaded, (b) no inference
     * is in flight, and (c) there is something to send — text or an
     * attached image (VLM only).
     */
    private fun refreshSendButtonState() {
        // Startup callbacks and document-state refreshes can arrive while the
        // activity is still binding views. Never dereference a lateinit view
        // until the complete composer/control set exists.
        if (!::etInput.isInitialized || !::btnSend.isInitialized || !::btnStop.isInitialized) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val hasText = etInput.text?.isNotBlank() == true
            btnSend.isEnabled = hasText && !isGenerating && !medicalImporting && !medicalExporting && modelLoadJob?.isActive != true
            btnAttachText.isEnabled = !isGenerating && !medicalImporting && !medicalExporting
            if (::btnSaveHistory.isInitialized && ::btnClearHistory.isInitialized) {
                val canManageChat = !isGenerating && !medicalImporting && !medicalExporting
                btnSaveHistory.isEnabled = canManageChat && medicalChatHistory.hasMessages
                btnClearHistory.isEnabled = canManageChat
            }
            btnStop.visibility = if (isGenerating && !medicalImporting) View.VISIBLE else View.GONE
        }
    }

    /** Checks SDK-managed models plus persistent direct-download GGUF files. */
    private suspend fun isModelDownloaded(modelData: ModelData): Boolean =
        ModelPathResolver.isAvailable(this, modelData)

    /**
     * MainActivity can be destroyed/recreated while the foreground API service
     * keeps the process and native model alive. Reuse that process-owned wrapper
     * instead of allocating the same model again.
     */
    private fun adoptProcessModelIfPresent(): Boolean {
        if (hasLoadedModel()) return true
        val active = InferenceBridge.activeSnapshot() ?: return false
        val model = modelList.firstOrNull { it.id == active.modelId }

        when {
            active.llm != null -> {
                llmWrapper = active.llm
                isLoadLlmModel = true
                isLoadVlmModel = false
                vlmVisionConfig = null
            }
            active.vlm != null -> {
                vlmWrapper = active.vlm
                isLoadVlmModel = true
                isLoadLlmModel = false
                vlmVisionConfig = active.visionConfig
            }
            else -> return false
        }

        nativeRuntimeWasUsed = true
        startupModelRestoreAttempted = true
        selectModelId = model?.id ?: active.modelId
        if (model != null) AppPreferences.setSelectedModelId(this, model.id)
        DiagnosticsLogger.checkpoint(
            "ACTIVE_MODEL_ADOPTED",
            "model=${active.modelName} runtime=${active.runtimeId} compute=${active.computeUnit.orEmpty()} context=${active.contextTokens}",
        )
        updateUiForLoadedModel()
        return true
    }

    private fun maybeRestoreStartupModel() {
        if (!sdkReady || !uiReady || startupModelRestoreAttempted || hasLoadedModel()) return
        if (adoptProcessModelIfPresent()) return

        // A prior process death during native creation may indicate an incompatible
        // or too-large model. Do not auto-enter a crash loop; let the warning be
        // acknowledged and require an explicit load for this session.
        if (DiagnosticsLogger.wasModelLoadInterrupted()) {
            AppPreferences.clearPendingModelLoad(this)
            startupModelRestoreAttempted = true
            return
        }

        val pending = AppPreferences.getPendingModelLoad(this)
        val remembered = AppPreferences.getLastLoadedModel(this) ?: migrateLegacyLastLoadedModel()
        val requestedModelId = pending?.modelId ?: remembered?.modelId ?: return
        val requestedCompute = pending?.computeUnit ?: remembered?.computeUnit ?: return
        startupModelRestoreAttempted = true
        if (pending != null) AppPreferences.clearPendingModelLoad(this)

        val model = modelList.firstOrNull { it.id == requestedModelId }
        if (model == null) {
            DiagnosticsLogger.log(
                "WARN",
                TAG,
                "startup model restore skipped; catalog entry missing id=$requestedModelId",
            )
            return
        }
        val computeUnit = preferredSupportedCompute(model, requestedCompute)
        AppPreferences.setSelectedModelId(this, model.id)
        syncSelectedModelFromPreferences()
        DiagnosticsLogger.checkpoint(
            if (pending != null) "SAFE_RUNTIME_RESUME" else "STARTUP_MODEL_RESTORE",
            "model=${model.modelName} compute=$computeUnit",
        )

        // Availability can touch the SDK model manager and filesystem; never do
        // that work on the UI thread during startup.
        modelScope.launch {
            if (!runCatching { isModelDownloaded(model) }.getOrDefault(false)) {
                DiagnosticsLogger.log(
                    "WARN",
                    TAG,
                    "startup model restore skipped; model is no longer available id=${model.id}",
                )
                runOnUiThread { refreshSelectedModelUi() }
                return@launch
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || hasLoadedModel()) return@runOnUiThread
                llLoading.visibility = View.VISIBLE
                vTip.visibility = View.VISIBLE
                val nGpuLayers = if (computeUnit == (ComputeUnitValue.CPU.value ?: "cpu")) 0 else -1
                loadModel(
                    selectModelData = model,
                    modelDataPluginId = model.runtime ?: "llama_cpp",
                    nGpuLayers = nGpuLayers,
                    deviceId = computeUnit,
                    bypassFreshRuntimeGuard = true,
                )
            }
        }
    }

    /**
     * v22.4 recorded completed native loads in diagnostics but did not yet have
     * a dedicated startup-model preference. Recover that last known-good load
     * once so upgrades get the new startup behavior immediately.
     */
    private fun migrateLegacyLastLoadedModel(): AppPreferences.LastLoadedModel? {
        if (DiagnosticsLogger.lastModelLoadStage() != "MODEL_LOAD_COMPLETE") return null
        val details = DiagnosticsLogger.interruptedModelDetails()
        val fields = details.split(' ')
            .mapNotNull { token ->
                val separator = token.indexOf('=')
                if (separator <= 0 || separator == token.lastIndex) null
                else token.substring(0, separator) to token.substring(separator + 1)
            }
            .toMap()
        val modelName = fields["model"] ?: return null
        val quant = fields["quant"]
        val rawCompute = fields["compute"] ?: return null
        val model = modelList.firstOrNull { candidate ->
            candidate.modelName == modelName && (quant.isNullOrBlank() || candidate.quant.orEmpty() == quant)
        } ?: return null
        val compute = preferredSupportedCompute(model, rawCompute)
        AppPreferences.rememberSuccessfulModelLoad(this, model.id, compute)
        DiagnosticsLogger.log(
            "INFO",
            TAG,
            "migrated last successful model preference id=${model.id} compute=$compute",
        )
        return AppPreferences.LastLoadedModel(model.id, compute)
    }

    private fun preferredSupportedCompute(model: ModelData, preferred: String): String {
        val supported = model.getSupportPluginIds()
        if (preferred in supported) return preferred
        val npu = ComputeUnitValue.NPU.value ?: "npu"
        val hybrid = "hybrid"
        val gpu = ComputeUnitValue.GPU.value ?: "gpu"
        val cpu = ComputeUnitValue.CPU.value ?: "cpu"
        return listOf(npu, hybrid, gpu, cpu).firstOrNull { it in supported }
            ?: supported.firstOrNull()
            ?: npu
    }

    private fun restartIntoFreshRuntime(
        selectModelData: ModelData,
        computeUnit: String,
    ) {
        AppPreferences.setPendingModelLoad(this, selectModelData.id, computeUnit)
        DiagnosticsLogger.checkpoint(
            "SAFE_RUNTIME_RESTART",
            "model=${selectModelData.modelName} compute=$computeUnit",
        )
        AppPreferences.setResumeServerAfterRestart(this, false)
        Toast.makeText(this, "Restarting the model engine for a clean switch…", Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, RuntimeRestartActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
        )
        finishAffinity()
        Process.killProcess(Process.myPid())
    }

    private fun recursiveSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { recursiveSizeBytes(it) } ?: 0L
    }

    /**
     * Switch either the active model or the active model's compute backend.
     * GenieX native/driver allocations are safest when the replacement runtime
     * starts in a fresh process, so the active wrapper is destroyed first and
     * the restart hand-off reloads the requested model automatically.
     */
    private fun switchLoadedModel(
        selectModelData: ModelData,
        requestedCompute: String,
    ) {
        val sameModel = InferenceBridge.activeModelId == selectModelData.id
        val currentCompute = InferenceBridge.requestedComputeUnit
        if (sameModel && currentCompute.equals(requestedCompute, ignoreCase = true)) {
            llLoading.visibility = View.INVISIBLE
            vTip.visibility = View.GONE
            Toast.makeText(
                this,
                "${selectModelData.displayName} is already active on ${requestedCompute.uppercase()}.",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (modelLoadJob?.isActive == true) {
            llLoading.visibility = View.INVISIBLE
            vTip.visibility = View.GONE
            Toast.makeText(this, "A model operation is already in progress.", Toast.LENGTH_SHORT).show()
            return
        }
        if (isGenerating || medicalImporting) {
            llLoading.visibility = View.INVISIBLE
            vTip.visibility = View.GONE
            Toast.makeText(this, "Finish or stop the current inference before switching compute/model.", Toast.LENGTH_SHORT).show()
            return
        }

        llLoading.visibility = View.VISIBLE
        vTip.visibility = View.VISIBLE
        val switchJob = modelScope.launch {
            try {
                val ran = InferenceBridge.tryRunExclusive {
                    // Hold exclusive ownership while unloading the native wrapper.
                    destroyLoadedModelLocked()
                }
                if (!ran) {
                    runOnUiThread {
                        llLoading.visibility = View.INVISIBLE
                        vTip.visibility = View.GONE
                        Toast.makeText(
                            this@MainActivity,
                            "The active model is busy. Try switching again when inference finishes.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return@launch
                }

                DiagnosticsLogger.checkpoint(
                    if (sameModel) "COMPUTE_SWITCH_UNLOAD_COMPLETE" else "MODEL_SWITCH_UNLOAD_COMPLETE",
                    "next=${selectModelData.modelName} from=${currentCompute.orEmpty()} compute=$requestedCompute",
                )
                runOnUiThread {
                    // Model changes may restart the process; export the chat first.
                    updateUiAfterModelUnload(showToast = false)
                    restartIntoFreshRuntime(
                        selectModelData,
                        requestedCompute,
                    )
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                DiagnosticsLogger.log("ERROR", TAG, "automatic model switch unload failed", error)
                runOnUiThread {
                    llLoading.visibility = View.INVISIBLE
                    vTip.visibility = View.GONE
                    Toast.makeText(
                        this@MainActivity,
                        error.message ?: "Could not unload the active model for switching.",
                        Toast.LENGTH_LONG,
                    ).show()
                    refreshSelectedModelUi()
                }
            }
        }
        modelLoadJob = switchJob
        switchJob.invokeOnCompletion {
            if (modelLoadJob === switchJob) modelLoadJob = null
        }
    }

    private fun loadModel(
        selectModelData: ModelData,
        modelDataPluginId: String,
        nGpuLayers: Int,
        deviceId: String? = null,
        bypassFreshRuntimeGuard: Boolean = false,
    ) {
        val requestedCompute: String = deviceId ?: ComputeUnitValue.NPU.value ?: "npu"
        // A foreground service may have kept the process-owned model alive while
        // this Activity was recreated. Adopt it before deciding whether this is
        // a new load or a model switch.
        if (!hasLoadedModel() && InferenceBridge.isLoaded()) adoptProcessModelIfPresent()
        if (hasLoadedModel()) {
            switchLoadedModel(selectModelData, requestedCompute)
            return
        }
        if (nativeRuntimeWasUsed && !bypassFreshRuntimeGuard) {
            restartIntoFreshRuntime(selectModelData, requestedCompute)
            return
        }
        if (modelLoadJob?.isActive == true) {
            Toast.makeText(this, "A model is already loading.", Toast.LENGTH_SHORT).show()
            return
        }
        DiagnosticsLogger.markModelLoadStart(
            "model=${selectModelData.modelName} quant=${selectModelData.quant.orEmpty()} runtime=${selectModelData.runtime.orEmpty()} compute=$requestedCompute",
        )
        val loadJob = modelScope.launch {
            DiagnosticsLogger.modelLoadStage("RESET_LOAD_STATE_BEGIN")
            resetLoadState()
            DiagnosticsLogger.modelLoadStage("RESET_LOAD_STATE_COMPLETE")

            DiagnosticsLogger.modelLoadStage("PATH_RESOLUTION_BEGIN", "model=${selectModelData.modelName}")
            val paths = ModelPathResolver.resolve(this@MainActivity, selectModelData)
            if (paths == null) {
                DiagnosticsLogger.modelLoadStage("PATH_RESOLUTION_FAILED", "model=${selectModelData.modelName}")
                onLoadModelFailed("model paths unavailable — pull it first")
                return@launch
            }
            DiagnosticsLogger.modelLoadStage(
                "PATH_RESOLUTION_COMPLETE",
                "modelName=${paths.model_name} runtimeId=${paths.runtime_id} modelPath=${paths.model_path} " +
                    "tokenizerPath=${paths.tokenizer_path} mmprojPath=${paths.mmproj_path.orEmpty()}",
            )
            DiagnosticsLogger.recordModelFiles(
                modelName = selectModelData.modelName,
                runtimeId = paths.runtime_id.ifEmpty { modelDataPluginId },
                computeUnit = requestedCompute,
                modelPath = paths.model_path,
                tokenizerPath = paths.tokenizer_path,
                mmprojPath = paths.mmproj_path,
            )

            val memoryInfo = ActivityManager.MemoryInfo().also {
                (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it)
            }
            val availableBytes = memoryInfo.availMem
            val modelPathFile = File(paths.model_path)
            val modelSizeRoot = if (
                paths.runtime_id.equals("qairt", ignoreCase = true) && modelPathFile.isFile
            ) {
                modelPathFile.parentFile ?: modelPathFile
            } else {
                modelPathFile
            }
            val modelBytes = recursiveSizeBytes(modelSizeRoot)
            DiagnosticsLogger.log(
                "INFO",
                "Memory",
                "load preflight model=${selectModelData.displayName} runtime=${paths.runtime_id.ifEmpty { modelDataPluginId }} " +
                    "compute=$requestedCompute available=${formatGiB(availableBytes)} modelFiles=${formatGiB(modelBytes)} " +
                    "lowMemory=${memoryInfo.lowMemory} threshold=${formatGiB(memoryInfo.threshold)}",
            )
            DiagnosticsLogger.modelLoadStage(
                "MEMORY_PREFLIGHT_COMPLETE",
                "availableBytes=$availableBytes modelBytes=$modelBytes",
            )
            if (memoryInfo.lowMemory) {
                DiagnosticsLogger.modelLoadStage(
                    "MEMORY_PREFLIGHT_BLOCKED",
                    "availableBytes=$availableBytes threshold=${memoryInfo.threshold} reason=android_low_memory",
                )
                onLoadModelFailed(
                    "Android is already reporting low-memory pressure. Close other apps or reboot before loading a model.",
                )
                return@launch
            }

            selectModelData.minAvailableMemoryGiB?.let { minGiB ->
                val minimumBytes = (minGiB * GIB_BYTES.toDouble()).toLong()
                if (availableBytes > 0L && availableBytes < minimumBytes) {
                    DiagnosticsLogger.modelLoadStage(
                        "MEMORY_PREFLIGHT_BLOCKED",
                        "availableBytes=$availableBytes minimumBytes=$minimumBytes reason=model_threshold",
                    )
                    onLoadModelFailed(
                        "Load blocked because available memory is below this model's safe threshold. " +
                            "${selectModelData.displayName} recommends ${String.format(Locale.US, "%.1f", minGiB)} GiB free, " +
                            "but Android reports ${formatGiB(availableBytes)}. " +
                            "Use a smaller model, close other apps, or reboot and try again.",
                    )
                    return@launch
                }
            }

            // GPU model loading can temporarily require another large chunk of
            // shared system memory in addition to the GGUF itself. Android may
            // kill the entire process instead of delivering an exception when
            // that pressure becomes too high, so preflight the load and prefer
            // a clear error over a low-memory process death.
            if (requestedCompute == ComputeUnitValue.GPU.value) {
                val recommendedBytes =
                    if (modelBytes > 0L) {
                        modelBytes + maxOf(GPU_MIN_EXTRA_HEADROOM_BYTES, modelBytes / 2)
                    } else {
                        GPU_MIN_EXTRA_HEADROOM_BYTES
                    }
                DiagnosticsLogger.log(
                    "INFO",
                    "Memory",
                    "GPU preflight model=${selectModelData.displayName} available=${formatGiB(availableBytes)} " +
                        "model=${formatGiB(modelBytes)} recommended=${formatGiB(recommendedBytes)}",
                )
                if (availableBytes > 0L && availableBytes < recommendedBytes) {
                    DiagnosticsLogger.modelLoadStage(
                        "MEMORY_PREFLIGHT_BLOCKED",
                        "availableBytes=$availableBytes recommendedBytes=$recommendedBytes reason=gpu_headroom",
                    )
                    onLoadModelFailed(
                        "GPU load blocked to prevent a low-memory crash. " +
                            "Available ${formatGiB(availableBytes)}; about ${formatGiB(recommendedBytes)} recommended. " +
                            "Use NPU, close other apps, then try GPU again.",
                    )
                    return@launch
                }
            }

            // From here on, a native runtime may allocate accelerator/driver memory even
            // if builder creation eventually fails. Require a fresh process before the
            // next attempt so partial native teardown cannot poison a model switch.
            nativeRuntimeWasUsed = true

            // Manifest-written runtime_id wins when present; fall back to
            // the user's UI selection for GGUF models that skip the manifest.
            val pluginId = paths.runtime_id.ifEmpty { modelDataPluginId }
            val resolvedDeviceId = deviceId
            DiagnosticsLogger.modelLoadStage(
                "RUNTIME_RESOLVED",
                "pluginId=$pluginId requestedCompute=$requestedCompute deviceId=${resolvedDeviceId.orEmpty()} type=${selectModelData.type}",
            )
            when (selectModelData.type) {
                "chat", "llm" -> {
                    // QAIRT rejects non-zero n_ctx / n_gpu_layers (both fixed at compile
                    // time in the AI Hub bundle) — and the Kotlin ModelConfig defaults
                    // are non-zero, so zero them explicitly for the qairt path.
                    val isQairt = pluginId == "qairt"
                    val requestedContext = if (isQairt) 0 else
                        AppPreferences.getTextContext(this@MainActivity, selectModelData.id)
                    val llamaTuning = if (isQairt) null else
                        PerformanceTuning.llamaConfig(availableBytes, requestedCompute, requestedContext)
                    val conf =
                        if (isQairt) {
                            ModelConfig(nCtx = 0, nGpuLayers = 0)
                        } else {
                            ModelConfig(
                                nCtx = llamaTuning!!.nCtx,
                                nThreads = llamaTuning.nThreads,
                                nBatch = llamaTuning.nBatch,
                                nUBatch = llamaTuning.nUBatch,
                                nGpuLayers = nGpuLayers,
                            )
                        }
                    DiagnosticsLogger.modelLoadStage(
                        "LLM_CONFIG_READY",
                        if (isQairt) {
                            "runtime=$pluginId compute=$requestedCompute nCtx=0 nGpuLayers=0 thinking=$enableThinking"
                        } else {
                            "runtime=$pluginId compute=$requestedCompute nCtx=${llamaTuning!!.nCtx} " +
                                "nThreads=${llamaTuning.nThreads} nBatch=${llamaTuning.nBatch} " +
                                "nUBatch=${llamaTuning.nUBatch} nGpuLayers=$nGpuLayers thinking=$enableThinking requestedContext=$requestedContext availableBytes=$availableBytes contextPolicy=${if (requestedContext == 0) "auto" else "fixed"}"
                        },
                    )
                    DiagnosticsLogger.modelLoadStage("LLM_BUILDER_CREATE_BEGIN")
                    val builder = LlmWrapper.builder()
                    DiagnosticsLogger.modelLoadStage("LLM_BUILDER_CREATE_COMPLETE")
                    val createInput = LlmCreateInput(
                        model_path = paths.model_path,
                        tokenizer_path = paths.tokenizer_path,
                        config = conf,
                        runtime_id = pluginId,
                        compute_unit = resolvedDeviceId ?: ComputeUnitValue.NPU.value ?: "npu",
                    )
                    DiagnosticsLogger.modelLoadStage("LLM_CREATE_INPUT_BEGIN")
                    val configuredBuilder = builder.llmCreateInput(createInput)
                    DiagnosticsLogger.modelLoadStage("LLM_CREATE_INPUT_COMPLETE")
                    DiagnosticsLogger.modelLoadStage("LLM_BUILD_ENTER")
                    configuredBuilder.build()
                        .onSuccess { wrapper ->
                            DiagnosticsLogger.modelLoadStage("LLM_BUILD_RETURNED_SUCCESS")
                            isLoadLlmModel = true
                            llmWrapper = wrapper
                            InferenceBridge.setLlm(
                                wrapper,
                                selectModelData.id,
                                selectModelData.displayName,
                                requestedCompute,
                                pluginId,
                                if (isQairt) PerformanceTuning.QAIRT_CONTEXT_BUDGET_TOKENS else llamaTuning!!.nCtx,
                            )
                            DiagnosticsLogger.markModelLoadComplete("${selectModelData.modelName} compute=$requestedCompute")
                            AppPreferences.rememberSuccessfulModelLoad(
                                this@MainActivity,
                                selectModelData.id,
                                requestedCompute,
                            )
                            onLoadModelSuccess("LLM model loaded")
                        }.onFailure { error ->
                            DiagnosticsLogger.modelLoadStage(
                                "LLM_BUILD_RETURNED_FAILURE",
                                "type=${error::class.java.name} message=${error.message.orEmpty()}",
                            )
                            onLoadModelFailed(error.message.toString())
                        }
                }

                "multimodal", "vlm" -> {
                    val isNpuVlm = pluginId == "qairt"
                    // Size image preprocessing from the tower this model actually
                    // ships, not from a constant: Qwen3.5-VL is 768/16 (576
                    // tokens) but Qwen2.5-VL is 560/14 (1600), so one hardcoded
                    // number mis-sizes every other model in the catalog.
                    vlmVisionConfig =
                        paths.mmproj_path?.takeIf { it.isNotEmpty() }?.let { GgufVisionReader.read(File(it)) }
                    vlmVisionConfig?.let {
                        Log.d(
                            TAG,
                            "vision tower: ${it.imageSize}px, patch ${it.patchSize}, " +
                                "merge ${it.spatialMergeSize} -> ${it.tokenCount} image tokens",
                        )
                    } ?: Log.w(TAG, "no vision config from mmproj; preprocessing at $FALLBACK_VLM_IMAGE_SIZE")
                    val config =
                        if (isNpuVlm) {
                            // QAIRT rejects non-zero n_ctx / n_gpu_layers for VLM too.
                            ModelConfig(nCtx = 0, nGpuLayers = 0, nThreads = 8)
                        } else {
                            ModelConfig(
                                // One image costs tokenCount tokens (576 on
                                // Qwen3.5-VL, 1600 on Qwen2.5-VL). nCtx = 1024
                                // left too little room for the prompt plus a
                                // reply, and a second image turn died inside
                                // mtmd_tokenize with "failed to initialize
                                // batch". Leave room for an image, its answer and
                                // a follow-up turn.
                                nCtx = vlmContextSize(vlmVisionConfig),
                                nThreads = 4,
                                nBatch = 1,
                                nUBatch = 1,
                                nGpuLayers = nGpuLayers,
                            )
                        }
                    DiagnosticsLogger.modelLoadStage(
                        "VLM_CONFIG_READY",
                        "runtime=$pluginId compute=${resolvedDeviceId ?: ComputeUnitValue.NPU.value} " +
                            "nCtx=${if (isNpuVlm) 0 else vlmContextSize(vlmVisionConfig)} " +
                            "nGpuLayers=${if (isNpuVlm) 0 else nGpuLayers} nThreads=${if (isNpuVlm) 8 else 4}",
                    )
                    DiagnosticsLogger.modelLoadStage("VLM_BUILDER_CREATE_BEGIN")
                    val builder = VlmWrapper.builder()
                    DiagnosticsLogger.modelLoadStage("VLM_BUILDER_CREATE_COMPLETE")
                    val createInput = VlmCreateInput(
                        model_path = paths.model_path,
                        mmproj_path = paths.mmproj_path,
                        config = config,
                        runtime_id = pluginId,
                        compute_unit = resolvedDeviceId ?: ComputeUnitValue.NPU.value ?: "npu",
                    )
                    DiagnosticsLogger.modelLoadStage("VLM_CREATE_INPUT_BEGIN")
                    val configuredBuilder = builder.vlmCreateInput(createInput)
                    DiagnosticsLogger.modelLoadStage("VLM_CREATE_INPUT_COMPLETE")
                    DiagnosticsLogger.modelLoadStage("VLM_BUILD_ENTER")
                    configuredBuilder.build()
                        .onSuccess {
                            DiagnosticsLogger.modelLoadStage("VLM_BUILD_RETURNED_SUCCESS")
                            isLoadVlmModel = true
                            vlmWrapper = it
                            InferenceBridge.setVlm(
                                it,
                                selectModelData.id,
                                selectModelData.displayName,
                                requestedCompute,
                                pluginId,
                                if (isNpuVlm) PerformanceTuning.QAIRT_CONTEXT_BUDGET_TOKENS else vlmContextSize(vlmVisionConfig),
                                vlmVisionConfig,
                            )
                            DiagnosticsLogger.markModelLoadComplete("${selectModelData.modelName} compute=$requestedCompute")
                            AppPreferences.rememberSuccessfulModelLoad(
                                this@MainActivity,
                                selectModelData.id,
                                requestedCompute,
                            )
                            onLoadModelSuccess("VLM model loaded")
                        }.onFailure { error ->
                            DiagnosticsLogger.modelLoadStage(
                                "VLM_BUILD_RETURNED_FAILURE",
                                "type=${error::class.java.name} message=${error.message.orEmpty()}",
                            )
                            onLoadModelFailed(error.message.toString())
                        }
                }

                else -> {
                    DiagnosticsLogger.modelLoadStage("MODEL_TYPE_UNSUPPORTED", "type=${selectModelData.type}")
                    onLoadModelFailed("model type error")
                }
            }
        }
        modelLoadJob = loadJob
        loadJob.invokeOnCompletion {
            if (modelLoadJob === loadJob) modelLoadJob = null
        }
    }

    private fun downloadModel(selectModelData: ModelData) {
        val active = ModelDownloadService.currentState()
        if (active.isRunning) {
            Toast
                .makeText(
                    this@MainActivity,
                    "${active.displayName ?: "A model"} is already downloading in the background",
                    Toast.LENGTH_SHORT,
                ).show()
            return
        }
        ModelDownloadCoordinator.compatibilityError(selectModelData)?.let { message ->
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            return
        }
        if (ModelDownloadCoordinator.isAiHub(selectModelData) && selectModelData.chipset.isNullOrBlank()) {
            Toast.makeText(
                this@MainActivity,
                "AI Hub models require a chipset. Update model_list.json.",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }

        llDownloading.visibility = View.VISIBLE
        tvDownloadProgress.text = "0%"
        pbDownloading.progress = 0
        ModelDownloadService.start(this, selectModelData)
    }

    private fun observeModelDownload() {
        modelScope.launch {
            ModelDownloadService.state.collect { download ->
                runOnUiThread {
                    if (isFinishing || isDestroyed || !::llDownloading.isInitialized) return@runOnUiThread
                    when (download.status) {
                        ModelDownloadService.Status.RUNNING -> {
                            llDownloading.visibility = View.VISIBLE
                            tvDownloadProgress.text = "${download.percent}%"
                            pbDownloading.progress = download.percent
                        }
                        ModelDownloadService.Status.COMPLETED -> {
                            tvDownloadProgress.text = "100%"
                            pbDownloading.progress = 100
                            llDownloading.visibility = View.GONE
                            refreshSelectedModelUi()
                        }
                        ModelDownloadService.Status.FAILED -> {
                            llDownloading.visibility = View.GONE
                            refreshSelectedModelUi()
                        }
                        ModelDownloadService.Status.CANCELLED -> {
                            llDownloading.visibility = View.GONE
                            tvDownloadProgress.text = "0%"
                        }
                        ModelDownloadService.Status.IDLE -> Unit
                    }
                }
            }
        }
    }

    private fun showAppMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add(0, MENU_MANAGE_MODELS, 0, "Manage models")
            activeModelForComputeSwitch()?.takeIf { it.getSupportPluginIds().size > 1 }?.let {
                val current = InferenceBridge.requestedComputeUnit?.uppercase().orEmpty()
                val suffix = if (current.isBlank()) "" else " • $current"
                menu.add(0, MENU_CHANGE_COMPUTE, 1, "Change compute$suffix")
            }
            menu.add(0, MENU_MEDICAL_LIBRARY, 2, "Medical library")
            menu.add(0, MENU_COPY, 5, "Copy last answer")
            menu.add(0, MENU_EXPORT, 6, "Save chat history (.txt)")
            menu.add(0, MENU_REGRESSION, 7, "Run regression tests")
            if (lastRegressionReport != null || regressionReportFile.baseFile.exists()) menu.add(0, MENU_REGRESSION_SAVE, 8, "Save last test report")
            menu.add(0, MENU_DIAGNOSTICS, 3, "Diagnostics")
            contextSettingsModel()?.let { menu.add(0, MENU_TEXT_CONTEXT, 4, "Text context window") }
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_MANAGE_MODELS -> btnModels.performClick()
                    MENU_CHANGE_COMPUTE -> showComputePickerForActiveModel()
                    MENU_MEDICAL_LIBRARY -> showMedicalLibrary()
                    MENU_COPY -> copyLastMedicalAnswer()
                    MENU_EXPORT -> exportMedicalConversation()
                    MENU_REGRESSION -> confirmRegression()
                    MENU_REGRESSION_SAVE -> saveRegressionReport()
                    MENU_DIAGNOSTICS -> btnDiagnostics.performClick()
                    MENU_TEXT_CONTEXT -> showTextContextSettings()
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
            show()
        }
    }

    private fun contextSettingsModel(): ModelData? {
        val model = activeModelForComputeSwitch()
            ?: modelList.firstOrNull { it.id == selectModelId } ?: return null
        val runtime = if (InferenceBridge.activeModelId == model.id) InferenceBridge.activeRuntimeId else model.runtime
        return model.takeIf { (it.type == "chat" || it.type == "llm") && runtime.equals("llama_cpp", ignoreCase = true) }
    }

    private fun showTextContextSettings() {
        val model = contextSettingsModel() ?: return
        if (modelLoadJob?.isActive == true || isGenerating || medicalImporting) {
            Toast.makeText(this, "Finish the current model operation first.", Toast.LENGTH_SHORT).show()
            return
        }
        val choices = PerformanceTuning.contextChoices()
        val labels = arrayOf("Auto (1024 / 2048, memory-aware)", "1024 tokens", "2048 tokens", "4096 tokens (experimental)", "8192 tokens (default)")
        val saved = PerformanceTuning.sanitizeContextChoice(AppPreferences.getTextContext(this, model.id))
        var selected = choices.indexOf(saved).coerceAtLeast(0)
        val active = InferenceBridge.activeModelId == model.id && hasLoadedModel()
        val preference = if (saved == 0) "Auto" else "$saved tokens"
        val status = if (active) "Active: ${InferenceBridge.contextWindowTokens} tokens. Saved: $preference." else "Saved: $preference. No active text model."
        // A single-choice dialog cannot also show a message reliably on all themes;
        // put the active context in its title and explain the change in a confirmation dialog.
        AlertDialog.Builder(this)
            .setTitle("${model.displayName}\n$status")
            .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                val requested = choices[selected]
                AlertDialog.Builder(this)
                    .setTitle("Save context for next model load?")
                    .setMessage("Larger contexts use more memory and may fail on your device. Fixed context choices are honored on the next load; only Auto reduces the context to 1024 when available RAM is below 4 GiB. Android memory safety checks still apply. The setting applies to this text model on its next load, not to the active session. Save your chat before unloading or restarting. If loading fails, return here and select Auto.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save") { _, _ ->
                        val ok = AppPreferences.setTextContext(this, model.id, requested)
                        Toast.makeText(this, if (ok) "Saved for next model load. Reload to apply." else "Could not save context preference.", Toast.LENGTH_LONG).show()
                    }
                    .show()
            }
            .show()
    }

    private fun activeModelForComputeSwitch(): ModelData? {
        val activeId = InferenceBridge.activeModelId ?: return null
        return modelList.firstOrNull { it.id == activeId }
    }

    private fun showComputePickerForActiveModel() {
        val model = activeModelForComputeSwitch()
        if (model == null || !hasLoadedModel()) {
            Toast.makeText(this, "Load a model first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (model.getSupportPluginIds().size <= 1) {
            Toast.makeText(this, "${model.displayName} only supports NPU on this runtime.", Toast.LENGTH_SHORT).show()
            return
        }
        startLoadModel(model)
    }

    private fun requestModelUnload() {
        if (!hasLoadedModel()) {
            Toast.makeText(this, "model not loaded", Toast.LENGTH_SHORT).show()
            return
        }
        if (isGenerating || medicalImporting) {
            Toast.makeText(this, "Finish or stop the current inference before unloading.", Toast.LENGTH_SHORT).show()
            return
        }
        modelScope.launch {
            try {
                val ran = InferenceBridge.tryRunExclusive { destroyLoadedModelLocked() }
                if (!ran) {
                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            "Model became busy. Try unload again when inference finishes.",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return@launch
                }
                DiagnosticsLogger.checkpoint("MODEL_UNLOAD", "fresh process required before next model load")
                runOnUiThread { updateUiAfterModelUnload(showToast = true) }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                DiagnosticsLogger.log("ERROR", TAG, "model unload failed", error)
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        error.message ?: "Model unload failed",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun requestModelLoad(selectModelData: ModelData) {
        if (medicalImporting || isGenerating) { Toast.makeText(this, "Finish the medical operation first", Toast.LENGTH_SHORT).show(); return }
        // Availability checks may query the SDK manager/filesystem. Keep them
        // off the main thread, then enter the normal compute-picker/load path.
        modelScope.launch {
            if (!runCatching { isModelDownloaded(selectModelData) }.getOrDefault(false)) {
                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "Model not downloaded — open Models and download it first.",
                        Toast.LENGTH_LONG,
                    ).show()
                    refreshSelectedModelUi()
                }
                return@launch
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) startLoadModel(selectModelData)
            }
        }
    }

    private fun setListeners() {
        btnModels.setOnClickListener {
            startActivityForResult(
                Intent(this, ModelManagementActivity::class.java),
                REQUEST_MODEL_MANAGEMENT,
            )
        }
        btnServer.setOnClickListener { showMedicalLibrary() }
        btnDiagnostics.setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }
        btnSettingsMenu.setOnClickListener { showAppMenu(it) }
        tvSelectedModelStatus.setOnClickListener {
            if (hasLoadedModel()) showComputePickerForActiveModel()
        }

        btnAttachText.setOnClickListener { showMedicalLibrary() }
        btnSaveHistory.setOnClickListener { exportMedicalConversation() }
        btnClearHistory.setOnClickListener { confirmClearMedicalHistory() }
        /*
         * Step 3. download model. ModelDownloadService owns the transfer, so
         * backgrounding or destroying this Activity does not cancel it. Cancel
         * stops the service job; Retry starts it again and resumes any .part file.
         */
        binding.btnCancelDownload.setOnClickListener {
            ModelDownloadService.cancel(this@MainActivity)
            tvDownloadProgress.text = "0%"
            binding.llDownloading.visibility = View.GONE
        }
        binding.btnRetryDownload.setOnClickListener {
            val failedId = ModelDownloadService.currentState().modelId ?: selectModelId
            val retryModel = modelList.firstOrNull { it.id == failedId } ?: return@setOnClickListener
            if (!ModelDownloadService.currentState().isRunning) downloadModel(retryModel)
        }
        btnDownload.setOnClickListener {
            val activeDownload = ModelDownloadService.currentState()
            if (activeDownload.isRunning) {
                if (activeDownload.modelId == selectModelId) {
                    binding.llDownloading.visibility = View.VISIBLE
                } else {
                    Toast
                        .makeText(
                            this@MainActivity,
                            "${activeDownload.displayName ?: "A model"} is currently downloading in the background.",
                            Toast.LENGTH_SHORT,
                        ).show()
                }
                return@setOnClickListener
            }
            val selectModelData = modelList.firstOrNull { it.id == selectModelId }
            if (selectModelData == null) {
                Toast.makeText(this@MainActivity, "No valid model is selected.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            downloadModel(selectModelData)
        }
        /*
         * Step 4. load model
         */
        btnLoadModel.setOnClickListener {
            val selectModelData = modelList.firstOrNull { it.id == selectModelId }
            if (selectModelData == null) {
                Toast.makeText(this@MainActivity, "No valid model is selected.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Log.d(TAG, "current select model data:$selectModelData")
            requestModelLoad(selectModelData)
        }

        /*
         * Step 5. send message
         */
        btnSend.setOnClickListener { sendMedicalQuestion() }

        /*
         * Step 6. others
         */
        btnUnloadModel.setOnClickListener { requestModelUnload() }
        btnStop.setOnClickListener {
            medicalStopRequested = true
            modelScope.launch { InferenceBridge.stopActiveStream() }
        }
    }

    private fun showMedicalLibrary() {
        if (isGenerating || medicalImporting || medicalExporting || modelLoadJob?.isActive == true) return
        AlertDialog.Builder(this)
            .setTitle("Offline medical library")
            .setMessage(medicalLibrary.status() + "\n\nImport prepared standalone .db files from your computer. Databases are copied into private app storage. No remote medical search is used.")
            .setPositiveButton("Import databases") { _, _ ->
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivityForResult(intent, REQUEST_MEDICAL_IMPORT)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun importMedicalFiles(data: Intent?) {
        if (isGenerating || medicalImporting || medicalExporting || modelLoadJob?.isActive == true) return
        val uris = mutableListOf<Uri>()
        data?.clipData?.let { c -> for (i in 0 until c.itemCount) uris.add(c.getItemAt(i).uri) }
        if (uris.isEmpty()) data?.data?.let { uris.add(it) }
        if (uris.isEmpty()) return
        medicalImporting = true
        refreshSendButtonState()
        messages.add(Message("Importing local database files. Keep the app open.", MessageType.PROFILE))
        reloadRecycleView()
        modelScope.launch {
            val results = mutableListOf<String>()
            try {
                for (uri in uris.distinct()) {
                    try { results.add("Imported: " + medicalLibrary.importFile(uri)) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { results.add("Import failed: " + (e.message ?: "Unknown error")) }
                }
            } finally {
                runOnUiThread {
                    medicalImporting = false
                    medicalState = null
                    if (!isDestroyed && !isFinishing) {
                        messages.add(Message(results.joinToString("\n") + "\n\n" + medicalLibrary.status(), MessageType.ASSISTANT))
                        reloadRecycleView()
                        refreshSendButtonState()
                    }
                }
            }
        }
    }

    private fun sendMedicalQuestion() {
        if (isGenerating || medicalImporting || medicalExporting || modelLoadJob?.isActive == true || InferenceBridge.isBusy()) return
        val question = etInput.text.toString().trim()
        if (question.isBlank()) return
        val previous = medicalState
        medicalStopRequested = false
        isGenerating = true
        etInput.setText("")
        etInput.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(etInput.windowToken, 0)
        val questionStarted = SystemClock.elapsedRealtime()
        medicalChatHistory.question(question, Instant.now().toString(),
            InferenceBridge.activeModelName ?: InferenceBridge.activeModelId ?: "No loaded model",
            InferenceBridge.requestedComputeUnit ?: "Not requested",
            if (InferenceBridge.isLoaded()) InferenceBridge.contextWindowTokens else null)
        messages.add(Message(question, MessageType.USER))
        adapter.notifyItemInserted(messages.lastIndex)
        requestChatBottomScroll(force = true)
        showLoadingIndicator()
        refreshSendButtonState()
        modelScope.launch {
            val result = executeMedicalQuestion(question, previous, questionStarted, progress={ updateMedicalProgress(it) })
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                isGenerating = false
                removeLoadingIndicatorOnMainThread()
                medicalState = if (medicalStopRequested) null else result.state
                val full = result.fullText()
                medicalChatHistory.response(full, Instant.now().toString(), SystemClock.elapsedRealtime() - questionStarted)
                messages.add(Message(result.answer, MessageType.ASSISTANT, evidence = result.evidence, diagnostics = result.diagnostics, actions = result.actions))
                adapter.notifyItemInserted(messages.lastIndex)
                trimUiTranscriptForMemory()
                refreshSendButtonState()
                requestChatBottomScroll(force = true)
            }
        }
    }

    private data class MedicalResult(val answer: String, val evidence: String?, val actions: List<String>,
        val state: MedicalConversation.State?, val diagnostics: String, val inferenceStatus: String) {
        fun fullText() = answer + (evidence?.let { "\n\n--- Source evidence ---\n$it" } ?: "") + "\n\n--- Performance ---\n$diagnostics"
    }

    // Shared production path: automated tests use the exact same routing and inference as Send.
    private suspend fun executeMedicalQuestion(question: String, previous: MedicalConversation.State?, questionStarted: Long, captureModelOutput: Boolean = false, progress:(String)->Unit = {}): MedicalResult {
            var nextState: MedicalConversation.State? = null
            var evidence: String? = null
            var actions: List<String> = emptyList()
            var retrievalMs = 0L
            var inferenceMs = 0L
            var validationMs = 0L
            var confidence = "Evidence confidence: native source retrieval; not scored (retrieval is not clinical verification)."
            var confidenceDetails = confidence
            var inferenceStatus = "Not needed (native retrieval)"
            val profiles = mutableListOf<InferenceBridge.MedicalProfile>()
            val modelOutputs = mutableListOf<String>()
            var generationAttempts = 0
            val answer = try {
                progress("Consulting the local medical library…")
                val lookupStarted = SystemClock.elapsedRealtime()
                var reply = medicalLibrary.answer(question, previous)
                retrievalMs = SystemClock.elapsedRealtime() - lookupStarted
                // AI-first educational response: one pass when sufficient; up to three passes with read-only lookups.
                var accepted: String? = null
                var retained = MedicalIntelligence.merge(emptyList(),reply.excerpts)
                val evidenceParts = mutableListOf(reply.text)
                val trace = mutableListOf<String>()
                val eligible = MedicalIntelligence.eligible(question,reply,previous)
                if (eligible && InferenceBridge.isLoaded() && !medicalStopRequested) {
                    if (reply.tools.isNotEmpty()) {
                        val t = SystemClock.elapsedRealtime()
                        val initial = reply.tools.take(3).map { medicalLibrary.retrieveTopic(question,it) }
                        initial.forEach { evidenceParts.add(it.text); retained = MedicalIntelligence.merge(retained,it.excerpts) }
                        retrievalMs += SystemClock.elapsedRealtime()-t
                        trace.add("Initial independent topic retrieval: ${reply.tools.take(3).joinToString()}")
                        val combined = MedicalAgent.combine(initial)
                        reply = combined.copy(tools=reply.tools,actions=(reply.actions+combined.actions).distinct().take(6))
                    }
                    if (previous?.educationalContext == true && MedicalIntelligence.followup(question)) {
                        retained=MedicalIntelligence.merge(retained,previous.records.take(12))
                    }
                    val outcome=MedicalIntelligence.run(question,previous,reply,retained,InferenceBridge.contextWindowTokens,
                        stopped={medicalStopRequested},
                        generate={ request,round ->
                            progress(if(request.reviewing) "Reviewing medical claims against evidence…" else if(request.thinking) "Reasoning over medical evidence…" else "Preparing a cited explanation…")
                            val t=SystemClock.elapsedRealtime()
                            generationAttempts++
                            val generation=InferenceBridge.generateText(listOf("user" to request.prompt),enableThinking=request.thinking,maxTokens=request.maxTokens)
                            val raw=generation.getOrNull()
                            generation.exceptionOrNull()?.let { error -> modelOutputs.add("Agent pass ${round+1} inference error: ${error.javaClass.simpleName}: ${error.message.orEmpty().take(800)}") }
                            inferenceMs+=SystemClock.elapsedRealtime()-t
                            InferenceBridge.lastMedicalProfile?.let{profiles.add(it)}
                            if(captureModelOutput)modelOutputs.add("Agent pass ${round+1}; review=${request.reviewing}; thinking=${request.thinking}; supplied IDs=${request.packet.sources.map{it.id}}; final output: ${MedicalIntelligence.finalText(raw).take(5000)}")
                            raw
                        },fetch={ lookup,offered ->
                            progress("Looking up additional medical evidence…")
                            val fetch=SystemClock.elapsedRealtime()
                            val result=medicalLibrary.agentLookup(lookup,offered)
                            retrievalMs+=SystemClock.elapsedRealtime()-fetch
                            result
                        },verify=true)
                    retained=outcome.records
                    confidence=if(outcome.accepted!=null) outcome.assessment?.summary() ?: "Evidence confidence: no completed claim review; not scored." else if(generationAttempts==0) "Evidence confidence: no conversational inference attempted; local references only (not scored)." else "Evidence confidence: conversational answer unavailable; local references only (not scored)."
                    confidenceDetails=if(outcome.accepted!=null) outcome.assessment?.details() ?: confidence else confidence + (outcome.assessment?.let{"\nRejected draft diagnostics:\n${it.details()}"} ?: "")
                    accepted=outcome.accepted
                    inferenceStatus=outcome.status
                    validationMs+=outcome.validationNs/1_000_000
                    trace.addAll(outcome.trace)
                    outcome.fetched.forEach{evidenceParts.add(it.text)}
                    if(accepted!=null)evidenceParts.add("Evidence supplied for final generation:\n"+MedicalEvidence.focusedText(outcome.supplied))
                } else if (eligible && !InferenceBridge.isLoaded()) { inferenceStatus="No loaded model; deterministic fallback"; confidence="Evidence confidence: no loaded model; source retrieval only, not scored."; confidenceDetails=confidence }
                if(trace.isNotEmpty())modelOutputs.add("Agent retrieval trace: ${trace.joinToString(" | ")}")
                actions=(reply.actions+retained.filter{it.id.startsWith("Section:")}.take(6).map{"section ${it.id.substringAfter(':')}"}).distinct().take(8)
                val nativeSummary=reply.summary ?: reply.text
                val fallbackSummary=if(eligible && reply.excerpts.isEmpty() && retained.isNotEmpty()) MedicalEvidence.focusedText(retained.filter{MedicalIntelligence.safeEvidence(it)}.take(3)) else nativeSummary
                val concise=if(accepted!=null) ("$accepted\n\nAI educational explanation; check against original sources." + (if(retained.any{it.id.startsWith("Interaction:")}) "\n\nInteraction evidence is category-matched; dependency logic and brand exceptions are not clinically validated. Not a completed interaction screen." else "") + (if(retained.any{it.id.startsWith("IV:")}) "\n\nExperimental observations only; not an administration recommendation. Reported differences do not establish causation." else "")) else if(eligible && InferenceBridge.isLoaded() && generationAttempts==0) "Conversational inference was not attempted: ${InferenceBridge.contextWindowTokens}-token configured context or insufficient eligible evidence. For a configurable text model, select 8192 tokens and reload if the context is too small.\n\n$fallbackSummary" else if(eligible && InferenceBridge.isLoaded()) "A supported conversational explanation could not be generated. Here is the retrieved reference information.\n\n$fallbackSummary" else nativeSummary
                if(accepted!=null || evidenceParts.size>1) evidence=evidenceParts.distinct().joinToString("\n\n---\n\n")
                if(eligible && retained.isNotEmpty())reply=reply.copy(excerpts=retained,topic=reply.topic ?: previous?.takeIf{MedicalIntelligence.followup(question)}?.topic ?: retained.first().sourceLabel?.substringBefore(" — ") ?: question.take(180))
                if (medicalStopRequested) { actions=emptyList(); "Stopped. No partial answer shown." } else {
                    if (reply.topic != null && reply.excerpts.isNotEmpty()) nextState = MedicalConversation.State(reply.topic, question, reply.excerpts, if(MedicalIntelligence.followup(question) && previous?.educationalContext==false) false else MedicalIntelligence.educational(question) && reply.excerpts.none{it.id.startsWith("IV:")})
                    else if (reply.title == "Which study?") nextState = previous
                    else if (reply.followup != null && reply.excerpts.isNotEmpty()) nextState = MedicalConversation.State(reply.followup,question,reply.excerpts,MedicalSynthesis.educational(question))
                    nextState = nextState?.let { it.copy(turns=MedicalIntelligence.nextTurns(previous,question,it.topic,accepted ?: concise)) }
                    if (evidence == null && concise != reply.text) evidence = reply.text
                    (if(accepted!=null) concise else "## ${reply.title}\n\n$concise") + "\n\n$confidence"
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { "Medical retrieval failed. No model-memory answer was generated. ${e.message ?: "Unknown error"}\n\nEvidence confidence: unavailable." }
            val tokenStats = profiles.mapIndexed { i, p -> "\nPass ${i+1}: TTFT ${p.ttftMs} ms; prompt ${p.promptTokens} tokens; output ${p.generatedTokens} tokens; prefill ${p.prefillSpeed} tok/s; decode ${p.decodingSpeed} tok/s" }.joinToString("")
            val diagnostics = "$confidenceDetails\n\nRetrieval and evidence processing: $retrievalMs ms\nInference: $inferenceMs ms ($inferenceStatus)\nSelection validation: $validationMs ms\nEnd-to-end: ${SystemClock.elapsedRealtime() - questionStarted} ms\nRequested compute: ${InferenceBridge.requestedComputeUnit ?: "Not requested"}; configured context: ${if (InferenceBridge.isLoaded()) InferenceBridge.contextWindowTokens else "N/A"}\nTimings are wall-clock measurements; actual per-backend utilization is not measured.$tokenStats" + modelOutputs.joinToString("") { "\n$it" }
            return MedicalResult(answer, evidence, actions, nextState, diagnostics, inferenceStatus)
    }

    private fun confirmRegression() {
        if (isGenerating || medicalImporting || medicalExporting || modelLoadJob?.isActive == true || InferenceBridge.isBusy()) return
        AlertDialog.Builder(this).setTitle("Run medical regression tests")
            .setMessage("Runs the built-in synthetic questions against the installed library in a separate conversation. Includes model checks if a model is loaded. No patient data or network access. Your current chat is retained.")
            .setPositiveButton("Full suite") { _, _ -> runRegression(false) }
            .setNeutralButton("Quick suite") { _, _ -> runRegression(true) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun runRegression(quick:Boolean) {
        if (isGenerating || medicalImporting || medicalExporting || modelLoadJob?.isActive == true || InferenceBridge.isBusy()) return
        isGenerating = true
        medicalStopRequested = false
        refreshSendButtonState()
        val loaded = InferenceBridge.isLoaded()
        val installed = medicalLibrary.installed().toSet()
        val model = InferenceBridge.activeModelName ?: InferenceBridge.activeModelId ?: "No loaded model"
        val compute = InferenceBridge.requestedComputeUnit ?: "Not requested"
        val context = if (loaded) InferenceBridge.contextWindowTokens else null
        val build = packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        val cases = MedicalRegression.selected(quick)
        val expectedCount = cases.size + 2
        val savedContext = InferenceBridge.activeModelId?.let { AppPreferences.getTextContext(this, it) }
        val runtime = InferenceBridge.activeRuntimeId
        val dialog = AlertDialog.Builder(this).setTitle("Medical regression tests")
            .setMessage("Preparing ${expectedCount} checks…")
            .setCancelable(false)
            .setNegativeButton("Stop", null).create()
        regressionDialog = dialog
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
            medicalStopRequested = true
            dialog.setMessage("Stopping after the active operation…")
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).isEnabled = false
            modelScope.launch { InferenceBridge.stopActiveStream() }
        }
        modelScope.launch {
            val started = SystemClock.elapsedRealtime()
            val results = mutableListOf<MedicalRegression.Result>()
            var state: MedicalConversation.State? = null
            var lastGroup: String? = null
            var groupBlocked = false
            try {
                results.add(MedicalRegression.contextCheck(loaded, runtime, savedContext, context))
                for ((index, test) in cases.withIndex()) {
                    if (medicalStopRequested) break
                    runOnUiThread { if (!isFinishing && !isDestroyed && !medicalStopRequested) dialog.setMessage("${index + 2}/$expectedCount: ${test.id}") }
                    if (test.group != lastGroup) { state = null; groupBlocked = false; lastGroup = test.group }
                    if (!installed.containsAll(test.requires) || groupBlocked || (test.needsModel && !loaded)) {
                        results.add(MedicalRegression.Result(test.id, test.question, "SKIP", "Missing required library/model or prerequisite failed", 0, ""))
                        groupBlocked = true
                        continue
                    }
                    val t = SystemClock.elapsedRealtime()
                    val result = executeMedicalQuestion(test.question, state, t, captureModelOutput = true)
                    val elapsed = SystemClock.elapsedRealtime() - t
                    if (medicalStopRequested) {
                        results.add(MedicalRegression.Result(test.id, test.question, "CANCELLED", "Stopped by user", elapsed, result.fullText()))
                        break
                    }
                    val assessment = MedicalRegression.assess(test, result.answer, result.evidence.orEmpty(), result.inferenceStatus)
                    results.add(MedicalRegression.Result(test.id, test.question, assessment.first, assessment.second, elapsed, result.fullText()))
                    state = result.state
                    if (assessment.first == "FAIL" && state == null) groupBlocked = true
                }
                if (!medicalStopRequested) {
                    runOnUiThread { if (!isFinishing && !isDestroyed) dialog.setMessage("$expectedCount/$expectedCount: model evidence-selection probe") }
                    if (!loaded) results.add(MedicalRegression.Result("MODEL-01", MedicalRegression.probeQuestion, "SKIP", "Load a model to test inference", 0, ""))
                    else {
                        val packet = MedicalRegression.probe(context ?: 0)
                        val t = SystemClock.elapsedRealtime()
                        val generation = if (packet == null) null else InferenceBridge.generateText(listOf("user" to packet.first), enableThinking=false, maxTokens=32)
                        val raw = generation?.getOrNull()
                        val probeError = if (packet == null) "Probe prompt could not fit configured context" else generation?.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(800)}" } ?: if (raw.isNullOrBlank()) "Empty model output" else "None reported"
                        val elapsed = SystemClock.elapsedRealtime() - t
                        val selected = if (packet == null || raw == null) emptyList() else MedicalEvidence.selection(raw, packet.second)
                        val ok = selected.map { it.id } == listOf("SYNTHETIC:2")
                        val profile = if(packet == null) null else InferenceBridge.lastMedicalProfile
                        val detail = "Inference error: $probeError\nConfigured context: ${context ?: "N/A"}\nRaw output: ${raw ?: "No valid output"}\nSelected IDs: ${selected.map { it.id }}\nProfile: ${profile ?: "Unavailable"}"
                        results.add(MedicalRegression.Result("MODEL-01", MedicalRegression.probeQuestion, if (medicalStopRequested) "CANCELLED" else if (ok) "PASS" else "FAIL", "Expected exactly SYNTHETIC:2; selection probe, not clinical reasoning validation", elapsed, detail))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { results.add(MedicalRegression.Result("RUNNER", "", "FAIL", e.message ?: "Unexpected runner error", 0, "")) }
            val report = MedicalRegression.report(build, Instant.now().toString(), model, compute, context, installed, results, SystemClock.elapsedRealtime()-started, medicalStopRequested, expectedCount, if(quick) "Quick" else "Full")
            val persisted = runCatching {
                val output = regressionReportFile.startWrite()
                try { output.write(report.toByteArray(Charsets.UTF_8)); regressionReportFile.finishWrite(output) }
                catch (e: Exception) { regressionReportFile.failWrite(output); throw e }
            }.isSuccess
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                lastRegressionReport = report
                regressionDialog = null
                dialog.dismiss()
                isGenerating = false
                refreshSendButtonState()
                val summary = MedicalRegression.counts(results)
                AlertDialog.Builder(this@MainActivity).setTitle("Regression report ready")
                    .setMessage(summary + "\n\nSave one text file. Review the source excerpts before sharing." + if (persisted) "\nA private copy is retained for later export." else "\nPrivate copy could not be saved; export before closing the app.")
                    .setPositiveButton("Save report") { _, _ -> saveRegressionReport() }
                    .setNegativeButton("Later", null).show()
            }
        }
    }

    private fun saveRegressionReport() {
        if (isGenerating || medicalImporting || medicalExporting) return
        val report = lastRegressionReport ?: runCatching { regressionReportFile.readFully().toString(Charsets.UTF_8) }.getOrNull() ?: return
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US))
        pendingExport = PendingExport(report, false, regression = true)
        medicalExporting = true
        refreshSendButtonState()
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "geniex-medical-regression-$stamp.txt")
            }, REQUEST_MEDICAL_EXPORT)
        } catch (e: Exception) {
            pendingExport = null
            medicalExporting = false
            refreshSendButtonState()
            Toast.makeText(this, "Cannot open save picker. Test report retained.", Toast.LENGTH_LONG).show()
        }
    }

    private fun copyLastMedicalAnswer() {
        val answer = messages.lastOrNull { it.type == MessageType.ASSISTANT }?.fullText() ?: return
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("GenieX Medical", answer))
        Toast.makeText(this, "Copied last response", Toast.LENGTH_SHORT).show()
    }

    private fun clearMedicalHistory() {
        medicalState = null
        medicalChatHistory.clear()
        messages.clear()
        reloadRecycleView()
        refreshSendButtonState()
    }

    private fun confirmClearMedicalHistory() {
        if (isGenerating || medicalImporting || medicalExporting) return
        if (!medicalChatHistory.hasMessages) { clearMedicalHistory(); return }
        AlertDialog.Builder(this).setTitle("Clear chat?")
            .setMessage("Save your test conversation to a text file before starting a new chat, or discard it.")
            .setPositiveButton("Save & clear") { _, _ -> exportMedicalConversation(clearAfterSave = true) }
            .setNeutralButton("Discard") { _, _ -> clearMedicalHistory() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun exportMedicalConversation(clearAfterSave: Boolean = false) {
        if (isGenerating || medicalImporting || medicalExporting) return
        if (!medicalChatHistory.hasMessages) {
            Toast.makeText(this, "No chat history to save", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this).setTitle(if (clearAfterSave) "Save & clear chat" else "Save chat history")
            .setMessage("The text file contains your questions and local medical source excerpts. Choose a trusted local folder such as Downloads. Review for patient or proprietary data before sharing.")
            .setPositiveButton("Choose destination") { _, _ ->
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US))
                pendingExport = PendingExport(medicalChatHistory.render(Instant.now().toString()), clearAfterSave)
                medicalExporting = true
                refreshSendButtonState()
                try {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TITLE, "geniex-medical-chat-$stamp.txt")
                    }, REQUEST_MEDICAL_EXPORT)
                } catch (e: Exception) {
                    pendingExport = null
                    medicalExporting = false
                    refreshSendButtonState()
                    Toast.makeText(this, "Cannot open save picker. Chat retained.", Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun getAvailableMemoryBytes(): Long {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return info.availMem
    }

    private fun formatGiB(bytes: Long): String =
        String.format(Locale.US, "%.2f GiB", bytes.toDouble() / GIB_BYTES.toDouble())

    /** Must be called while [InferenceBridge] exclusive ownership is held. */
    private suspend fun destroyLoadedModelLocked() {
        when {
            isLoadVlmModel -> {
                vlmWrapper.stopStream()
                vlmWrapper.destroy()
            }
            isLoadLlmModel -> {
                llmWrapper.stopStream()
                llmWrapper.destroy()
            }
        }
        resetLoadState()
        InferenceBridge.clear()
        settleAfterNativeUnload()
    }

    private fun updateUiAfterModelUnload(showToast: Boolean) {
        vTip.visibility = View.GONE
        btnUnloadModel.visibility = View.GONE
        btnStop.visibility = View.GONE
        if (showToast) Toast.makeText(this, "Model unloaded", Toast.LENGTH_SHORT).show()
        refreshSendButtonState()
        refreshSelectedModelUi()
        refreshServerStatusUi()
    }

    private suspend fun settleAfterNativeUnload() {
        // GenieX may release large native / driver allocations asynchronously.
        // Give those allocations a short chance to drain before the user swaps
        // from NPU to GPU (or vice versa), which reduces transient peak memory.
        delay(MODEL_UNLOAD_SETTLE_MS)
        DiagnosticsLogger.log(
            "INFO",
            "Memory",
            "post-unload available=${formatGiB(getAvailableMemoryBytes())}",
        )
    }

    private fun startLoadModel(selectModelData: ModelData) {
        vTip.visibility = View.VISIBLE
        llLoading.visibility = View.VISIBLE

        val supported = selectModelData.getSupportPluginIds()
        Log.d(TAG, "supported compute units: $supported")
        DiagnosticsLogger.log("INFO", TAG, "model=${selectModelData.modelName} supportedCompute=$supported")

        // QAIRT bundles are NPU-only and do not need a picker.
        if (supported.size == 1 && supported[0] == "npu") {
            loadModel(
                selectModelData = selectModelData,
                modelDataPluginId = selectModelData.runtime ?: "qairt",
                nGpuLayers = 0,
                deviceId = ComputeUnitValue.NPU.value,
            )
            return
        }

        val dialogBinding = DialogSelectPluginIdBinding.inflate(layoutInflater)
        dialogBinding.rbCpu.visibility = if ("cpu" in supported) View.VISIBLE else View.GONE
        dialogBinding.rbGpu.visibility = if ("gpu" in supported) View.VISIBLE else View.GONE
        dialogBinding.rbNpu.visibility = if ("npu" in supported) View.VISIBLE else View.GONE
        dialogBinding.rbHybrid.visibility = if ("hybrid" in supported) View.VISIBLE else View.GONE
        dialogBinding.llGpuLayers.visibility = View.GONE

        val activeSameModel = InferenceBridge.activeModelId == selectModelData.id && hasLoadedModel()
        val preferredCompute = if (activeSameModel) {
            InferenceBridge.requestedComputeUnit
        } else {
            AppPreferences.getLastLoadedModel(this)
                ?.takeIf { it.modelId == selectModelData.id }
                ?.computeUnit
        }
        when (preferredSupportedCompute(selectModelData, preferredCompute.orEmpty())) {
            "hybrid" -> dialogBinding.rbHybrid.isChecked = true
            (ComputeUnitValue.GPU.value ?: "gpu") -> dialogBinding.rbGpu.isChecked = true
            (ComputeUnitValue.CPU.value ?: "cpu") -> dialogBinding.rbCpu.isChecked = true
            else -> dialogBinding.rbNpu.isChecked = true
        }

        val dialogOnClickListener =
            object : CustomDialogInterface.OnClickListener() {
                override fun onClick(dialog: DialogInterface?, which: Int) {
                    when (which) {
                        DialogInterface.BUTTON_POSITIVE -> {
                            val checkedId = dialogBinding.rgSelectPluginId.checkedRadioButtonId
                            val computeUnit = when (checkedId) {
                                R.id.rb_gpu -> ComputeUnitValue.GPU.value
                                R.id.rb_cpu -> ComputeUnitValue.CPU.value
                                R.id.rb_hybrid -> "hybrid"
                                else -> ComputeUnitValue.NPU.value
                            }
                            // GenieX rewrites the layer count for the selected compute
                            // unit. -1 means all eligible layers for GPU/NPU; CPU is 0.
                            val nGpuLayers = if (computeUnit == ComputeUnitValue.CPU.value) 0 else -1
                            dialog?.dismiss()
                            loadModel(
                                selectModelData = selectModelData,
                                modelDataPluginId = selectModelData.runtime ?: "llama_cpp",
                                nGpuLayers = nGpuLayers,
                                deviceId = computeUnit,
                            )
                        }

                        DialogInterface.BUTTON_NEGATIVE -> {
                            llLoading.visibility = View.INVISIBLE
                            vTip.visibility = View.GONE
                        }
                    }
                }
            }

        val alertDialog =
            AlertDialog.Builder(this)
                .setTitle(if (activeSameModel) "Change compute" else "Compute unit")
                .setMessage(
                    if (activeSameModel) {
                        "Switch ${selectModelData.displayName} to another compute backend. The current model will be unloaded first, then reloaded cleanly."
                    } else {
                        "Choose where this model should run. Hybrid still uses Hexagon NPU acceleration but lets llama.cpp schedule unsupported work efficiently on CPU."
                    },
                )
                .setView(dialogBinding.root)
                .setNegativeButton("Cancel", dialogOnClickListener)
                .setPositiveButton(if (activeSameModel) "Switch" else "Load", dialogOnClickListener)
                .setCancelable(false)
                .create()
        alertDialog.show()
        dialogOnClickListener.resetPositiveButton(alertDialog)
    }

    private fun isChatNearBottom(): Boolean {
        if (messages.isEmpty()) return true
        val recycler = binding.rvChat
        val layoutManager = recycler.layoutManager as? LinearLayoutManager ?: return !recycler.canScrollVertically(1)
        if (layoutManager.findLastVisibleItemPosition() < messages.lastIndex) return false
        val lastView = layoutManager.findViewByPosition(messages.lastIndex) ?: return !recycler.canScrollVertically(1)
        val viewportBottom = recycler.height - recycler.paddingBottom
        val thresholdPx = (CHAT_BOTTOM_THRESHOLD_DP * resources.displayMetrics.density).toInt()
        return layoutManager.getDecoratedBottom(lastView) - viewportBottom <= thresholdPx
    }

    /**
     * Keep a streaming answer pinned to its actual bottom after RecyclerView has
     * remeasured the Markdown TextView. scrollToPosition(lastIndex) is not enough
     * when the last message is taller than the viewport: it can anchor the item's
     * top/middle and repeatedly hide newly appended text.
     *
     * A user drag disables this behavior until they manually return near bottom.
     */
    private fun requestChatBottomScroll(force: Boolean = false) {
        if (force) chatAutoFollowEnabled = true
        if (!chatAutoFollowEnabled || messages.isEmpty() || chatBottomScrollPending) return
        chatBottomScrollPending = true
        binding.rvChat.doOnNextLayout {
            chatBottomScrollPending = false
            if (!chatAutoFollowEnabled || messages.isEmpty()) return@doOnNextLayout
            val recycler = binding.rvChat
            val layoutManager = recycler.layoutManager as? LinearLayoutManager ?: return@doOnNextLayout
            val lastPosition = messages.lastIndex
            val lastView = layoutManager.findViewByPosition(lastPosition)
            if (lastView == null) {
                // Initial insertion can be off-screen. Bring it into layout first;
                // the posted pass then bottom-aligns the now-attached item.
                layoutManager.scrollToPositionWithOffset(lastPosition, 0)
                recycler.post { requestChatBottomScroll() }
                return@doOnNextLayout
            }
            val viewportBottom = recycler.height - recycler.paddingBottom
            val itemBottom = layoutManager.getDecoratedBottom(lastView)
            val dy = itemBottom - viewportBottom
            if (dy > 0) recycler.scrollBy(0, dy)
        }
    }

    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MEDICAL_EXPORT) {
            val export = pendingExport
            pendingExport = null
            val uri = data?.data
            if (resultCode != Activity.RESULT_OK || uri == null || export == null) {
                medicalExporting = false
                refreshSendButtonState()
                return
            }
            modelScope.launch {
                val ok = runCatching {
                    contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                        stream.write(export.text.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("Cannot open export")
                }.isSuccess
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    medicalExporting = false
                    if (ok && export.clearAfterSave) clearMedicalHistory()
                    refreshSendButtonState()
                    Toast.makeText(this@MainActivity,
                        if (export.regression) { if (ok) "Test report saved" else "Save failed. Test report retained." } else if (!ok) "Save failed. Chat retained." else if (export.clearAfterSave) "Chat saved and cleared" else "Chat history saved",
                        Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        if (resultCode != Activity.RESULT_OK) return
        if (requestCode == REQUEST_MEDICAL_IMPORT) { importMedicalFiles(data); return }

        if (requestCode == REQUEST_MODEL_MANAGEMENT) {
            val modelId = data?.getStringExtra(ModelManagementActivity.EXTRA_SELECTED_MODEL_ID)
            val action = data?.getStringExtra(ModelManagementActivity.EXTRA_MODEL_ACTION)
            if (!modelId.isNullOrBlank()) {
                AppPreferences.setSelectedModelId(this, modelId)
                syncSelectedModelFromPreferences()
                refreshSelectedModelUi()
                when (action) {
                    ModelManagementActivity.ACTION_LOAD -> {
                        val selectedModel = modelList.firstOrNull { it.id == modelId }
                        if (selectedModel != null) requestModelLoad(selectedModel)
                    }
                    ModelManagementActivity.ACTION_UNLOAD -> requestModelUnload()
                }
            }
            return
        }

    }

    /** Keep the visible transcript bounded so long sessions do not retain an
     * ever-growing graph of message strings and spans. Export history remains separate.
     */
    private fun trimUiTranscriptForMemory() {
        var removed = 0
        var totalChars = messages.sumOf { it.content.length + (it.evidence?.length ?: 0) }
        while (messages.size > PerformanceTuning.MAX_UI_MESSAGES ||
            (messages.size > 2 && totalChars > PerformanceTuning.MAX_UI_CHARS)
        ) {
            val removedMessage = messages.removeAt(0)
            totalChars -= removedMessage.content.length + (removedMessage.evidence?.length ?: 0)
            removed += 1
        }
        if (removed <= 0) return

        if (loadingMessageIndex >= 0) loadingMessageIndex = (loadingMessageIndex - removed).coerceAtLeast(-1)
        adapter.notifyItemRangeRemoved(0, removed)
        DiagnosticsLogger.log(
            "INFO",
            "Memory",
            "trimmed visible chat transcript removed=$removed remaining=${messages.size}",
        )
    }

    private fun reloadRecycleView() {
        adapter.notifyDataSetChanged()
        requestChatBottomScroll(force = true)
    }

    private fun showLoadingIndicator() {
        runOnUiThread {
            if (loadingMessageIndex >= 0) return@runOnUiThread
            chatAutoFollowEnabled = true
            messages.add(Message("Consulting the local medical library…", MessageType.LOADING))
            loadingMessageIndex = messages.size - 1
            adapter.notifyItemInserted(loadingMessageIndex)
            requestChatBottomScroll(force = true)
        }
    }

    private fun updateMedicalProgress(status:String) {
        runOnUiThread {
            val idx=loadingMessageIndex
            if(!isFinishing && !isDestroyed && idx in messages.indices && messages[idx].type==MessageType.LOADING && messages[idx].content!=status){
                messages[idx]=messages[idx].copy(content=status)
                adapter.notifyItemChanged(idx)
            }
        }
    }

    private fun removeLoadingIndicatorOnMainThread() {
        val idx = loadingMessageIndex
        if (idx < 0 || idx >= messages.size) {
            loadingMessageIndex = -1
            return
        }
        if (messages[idx].type == MessageType.LOADING) {
            messages.removeAt(idx)
            adapter.notifyItemRemoved(idx)
        }
        loadingMessageIndex = -1
    }

    override fun onDestroy() {
        // Model downloads belong to the foreground service and intentionally
        // outlive this Activity. Only model-loading/inference work is cancelled.
        regressionDialog?.dismiss()
        modelLoadJob?.cancel()
        modelScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_MEDICAL_IMPORT = 3003
        private const val REQUEST_MEDICAL_EXPORT = 3004
        private const val MENU_MEDICAL_LIBRARY = 4106
        private const val MENU_COPY = 4107
        private const val MENU_EXPORT = 4108
        private const val MENU_REGRESSION = 4109
        private const val MENU_REGRESSION_SAVE = 4110
        private const val REQUEST_MODEL_MANAGEMENT = 3002
        private const val MENU_MANAGE_MODELS = 4101
        private const val MENU_DIAGNOSTICS = 4103
        private const val MENU_CHANGE_COMPUTE = 4104
        private const val MENU_TEXT_CONTEXT = 4105
        private const val TAG = "GenieXDemo"

        /**
         * Square edge length used for image preprocessing when the mmproj GGUF
         * does not declare one. Only a fallback — the real value is read per
         * model by [GgufVisionReader], since feeding a tower a smaller square
         * than it was trained on silently discards detail.
         */
        private const val GIB_BYTES = 1024L * 1024L * 1024L
        private const val GPU_MIN_EXTRA_HEADROOM_BYTES = GIB_BYTES
        private const val MODEL_UNLOAD_SETTLE_MS = 1500L
        private const val FALLBACK_VLM_IMAGE_SIZE = 448
        private const val CHAT_BOTTOM_THRESHOLD_DP = 72

        /** Room for an image, its answer, and a follow-up turn, over the image cost. */
        private const val VLM_CTX_HEADROOM = 2048

        /** nCtx must be at least this regardless of image cost. */
        private const val VLM_MIN_CTX = 4096

        /**
         * Context size that fits one image of [vision]'s token cost plus room to
         * answer and ask again. Rounded up to a power of two, which is what
         * llama.cpp KV-cache allocation prefers.
         */
        private fun vlmContextSize(vision: GgufVisionConfig?): Int {
            val needed = (vision?.tokenCount ?: 0) + VLM_CTX_HEADROOM
            var ctx = VLM_MIN_CTX
            while (ctx < needed) ctx *= 2
            return ctx
        }
    }
}
