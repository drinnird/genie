# GenieX Medical — alpha 1.1 (chat history export)

**For personal reference/engineering evaluation only. Not a validated medical device or medication administration decision tool.**

This is a source build based on the context-selector version you already installed. It retains the inference backends, model manager, and 1024/2048/4096/8192 context choices. It replaces the ordinary chat send handler with a local medical library search. The Web server activity and service are no longer registered; model downloads still require network permission. The app uses the same application ID and existing workflow. The Android APK is not built in this environment.

## 1. Prepare the local databases on Windows

Only use authorized local database copies and confirm that your license allows local indexing/processing. Close any process using the databases before preparing them. Put `tools/prepare_medical_library.py` into your existing `genietest` folder, alongside the four `.db` files, `main_database.cblite2`, and `cblite.exe`. Run in PowerShell:

```powershell
python .\prepare_medical_library.py . --cblite .\cblite.exe
```

This uses the same proven cblite CLI export command from the previous diagnostic, on a temporary copy. It excludes deleted records and the dataset labeled inactive (`preglac_f`); it preserves document IDs, dataset labels, nested fields, raw HTML, searchable plain text and index terms. It also makes consistent standalone snapshots of each of the four ordinary SQLite files, including committed WAL content. It creates a new `medical_import` folder with five `.db` files. It does not overwrite an existing folder, execute embedded medical content, or transmit data. Have several GB of spare disk space (temporary export/snapshot size depends on the actual library). It needs Python 3.10+ and the working cblite executable; no third-party Python packages. Use `--output .\medical_import_v2` to choose a different new output folder. For a quick IV-only test, `--sqlite-only` skips Couchbase; you can select just the IV file on the phone.

The Couchbase converter is tested with synthetic NDJSON and the confirmed schema, not the complete real Couchbase collection. The actual Windows CLI export was previously successful in the diagnostic; the new converter has not yet been run on those full records. This is a deliberate derived SQLite approach, not direct native Couchbase Lite access. The source Couchbase and ordinary SQLite files remain unchanged.

## 2. Build the app

Extract the ZIP. Replace the source in your existing private GenieX GitHub repository with the contents of the `geniex-medical-context` directory (not the extra enclosing folder). Keep your previous source/build as a backup. The `.github/workflows/build-geniex.yml` workflow remains present. Use the same GitHub Actions build workflow you used for the context update. Download the generated APK from the workflow/release and install it as an update using the same signing key and a higher versionCode. If Android rejects the signature, do not uninstall until you have backed up anything you need. Do not upload the medical databases, export NDJSON, or proprietary evidence into the GitHub repository, even a private one unless your license allows it. No medical records are bundled in the source ZIP.

## 3. Import locally on the phone

Copy the contents of `medical_import` (or just `trissels-iv-plain.db` first) to a local folder in your phone's Downloads. Open GenieX Medical, tap **Medical library** > **Import databases**, select the files (multi-select or one at a time). Keep the app open. The importer copies each file to app-private no-backup storage, checks required table/column structure and SQLite quick_check, and atomically replaces the previous version only on success. It reports each result. Make room for both the Downloads files and private copies; you can remove the staging files after successful import if you have a trusted backup. The original app/workspace models are unchanged. Do not select raw Couchbase `db.sqlite3` or a `.db` with a live WAL instead of a prepared snapshot.

Load Qwen3.5 2B on NPU, 4096 or 8192 context. Retrieval itself also works without a loaded model. For this alpha Qwen may choose up to three numbered excerpts; it does not get to rewrite facts. Malformed selections are rejected. The full source-result answer is rendered by the app whether or not model selection succeeds. This avoids the observed numeric swaps and false chemical-stability claims in free-generated text, but it is not full natural-language medical reasoning. Clinical validation and fine-tuning remain separate later milestones.

## 4. First acceptance tests

Use a fresh chat and ask these exact questions:

1. `Y-site compatibility of vancomycin and cefepime` — expected candidate names, not an automatic substitution. Combination products are distinct.
2. `Y-site compatibility of Vancomycin hydrochloride and Cefepime hydrochloride` — expected 8 matching source records (raw C=6, I=2 for your known snapshot), with methods, conditions, physical/chemical findings and citations. No blanket compatibility recommendation.
3. `compare IV records 6286821 7346233` — exact record comparison. Cefepime 20 → 40 mg/mL; vancomycin 5 → 5 mg/mL; chemical stability reported in the first, not assessed in the second; no causal inference. Record IDs only apply to the same database edition.
4. `IV record 7346233` — original record findings and citations.
5. `Admixture Vancomycin hydrochloride and Cefepime hydrochloride` — expected six result records, C=3/I=1/U=2. Not an administration recommendation.
6. `compare these studies` — explicit contextual follow-up after a successful pair search.
7. In gear menu **Copy last answer** or long-press the answer; **Save chat history (.txt)** or the visible **Save chat** button opens a save picker. **Clear chat** offers Save & clear, Discard or Cancel. Export only to a trusted local destination.
8. Clear chat, turn on airplane mode, repeat query to check offline access. Reopen the app and check import persistence.

For additional libraries, use `interaction between <two exact names>` (category candidate search, generic-side exceptions flagged, dependencies and brand exception logic not fully validated), `<exact drug/topic title> adverse effects` (section search), `section <id>` (inspect extended excerpt), `pill imprint <imprint>` (candidate list, not definitive identification), `calculator <name>` (reference text only, no embedded script execution). Unknown/ambiguous names produce suggestions or a no-evidence response, not model-memory chat. `help` lists supported query styles. Query routing is keyword based, not yet unrestricted natural-language understanding. No automated multi-drug regimen check, validated cross-database ID joins, exact concentration matching decision, pill-image matching or executable clinical calculator is provided. Patient education is not a professional disease treatment source.

## 5. Test status and limitations

- Standalone Kotlin evidence policy tests passed (numeric attribution, missing outcomes, strict selection parsing, conservative prompt budget).
- Python converter tests passed (synthetic nested documents, index terms, deleted/inactive exclusions, markup handling, WAL snapshot and original file hashes).
- Kotlin medical repository compiled using minimal Android API stubs. This is not an Android compile or device test. See `tests/medical` for portable tests.
- Android SDK/Gradle are not available here; full build, Android SQLite/SAF import, UI, memory, and actual NPU generation need device testing. If CI fails, share the build log; if import fails, share the error message, not the database.
- Text rendering preserves stored text as closely as practical but HTML/plain extraction may alter tables, formulas or spacing. Original raw monograph HTML is retained in the prepared database. Section display is bounded and labeled; large results are truncated with counts and explicit record inspection. Excerpts are not full papers. Source classifications and code mappings are not fully clinically validated. No claims of completeness or clinical safety from an empty result.

## Portable checks

```bash
python tests/medical/test_prepare.py
kotlinc apps/geniex_chat_android/src/main/java/com/geniex/demo/medical/MedicalEvidence.kt tests/medical/MedicalEvidenceTest.kt -include-runtime -d medical-policy.jar
java -jar medical-policy.jar
```

## Alpha 1.1 chat export

- Tap **Save chat** to save a UTF-8 text file, or **Clear chat > Save & clear** to save before clearing. The filename includes local date and time. Choose Downloads or another trusted local folder. No automatic upload occurs.
- Export includes numbered medical questions and responses, timestamps, requested compute, configured context, and end-to-end response time. Requested compute is not measured accelerator utilization. Loading messages and import logs are excluded. Excerpts are exported exactly as displayed by the medical answer engine; source sections already shortened by retrieval remain shortened.
- The transcript is kept separately from the bounded visible chat, so older completed answers are retained until Clear chat. It remains in activity memory, not a crash-recovery log; save before closing/restarting the activity. Cancellation or write failure does not clear the active session.
- The corrected Windows database preparation script is bundled, but no reconversion/reimport is needed for an in-place APK update. No changes to medical routing or inference.
- Test on device: send two questions, tap Save chat, save in Downloads, inspect text; cancel Save & clear and verify chat stays; repeat and save successfully, verify chat clears and next test starts at 1. The standalone transcript test passed; Android picker and layout have not been tested here.

Portable transcript test:
```bash
kotlinc apps/geniex_chat_android/src/main/java/com/geniex/demo/medical/MedicalChatHistory.kt tests/medical/MedicalChatHistoryTest.kt -include-runtime -d chat-history-test.jar
java -jar chat-history-test.jar
```
