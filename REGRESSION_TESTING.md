# Alpha 2.1 — On-device regression testing

Open the gear menu, choose **Run regression tests**, and confirm. Load your preferred model/backend/context first to include the model checks. Tests run serially through the production medical question pipeline, using separate per-topic conversation state. Existing chat and imported libraries are not cleared or changed. Test questions are fixed educational fixtures, not patient-specific requests.

At completion, choose **Save report** and select a local folder (e.g. Downloads). The single UTF-8 text report includes build and suite versions, installed library names, model/requested compute/context, structural check outcomes, full returned answers and available source excerpts, raw test model-selection output, and timing/profile information. The last completed or manually stopped report is also saved atomically in private app storage, and can be exported later from **Save last test report**. If the activity/process is killed before report completion, the in-progress report may be lost. Stop requests retain the completed portion when the active operation returns. No automatic upload or network operation is performed. Review source excerpts before sharing.

## Suite
13 production-pipeline cases cover IV Y-site and admixture, author and chemical-stability follow-ups, explicit study comparisons, drug mechanism and monitoring follow-up, heart failure topic discovery and exact topic, overdose, calculator intent, interaction exceptions, and AI-directed multi-topic lookup. A fourteenth check uses synthetic evidence to test actual model selection via the same inference bridge and selection validator. Missing required libraries/model are skipped. Structural markers are checked against the development library; changed source editions can cause failures even when retrieval is correct. Ambiguous qualitative outcomes require manual review. This is not a clinical validation suite. A native-only answer does not establish inference performance.

## Release policy
Keep stable test IDs and existing cases in `MedicalRegression.kt`; add new regression cases for each feature or defect fix, increment `suiteVersion`, and document deliberate changes to expected source IDs/counts. Never put expected answers into production prompts. Preserve explicit FAIL/REVIEW/SKIP/CANCELLED statuses rather than converting them into passes. Run `bash tests/medical/run_alpha2.sh` for JVM/SQLite fixture checks before packaging. Full Android compilation and physical device tests remain necessary.

No database reconversion or import changes in this release. Install with the same app ID and signing key using the existing GitHub Actions workflow; keep the original imported library and model files. Alpha 2.1 only adds the test runner and refactors the shared production path; it does not fix missing toxicology content or add unrestricted AI medical generation.

## Alpha 2.2 additions

SYNTH-01, SYNTH-02, SYNTH-03 require actual accepted model prose and require human review of semantic grounding. KNOW-01 checks optional discovery index (skipped if missing). TOPIC-01 now expects the adult overview, not a list of titles. Existing structural test expectations are checked against native evidence when an educational synthesis is shown. Report includes raw synthesis output during regression, not in ordinary chat. Keep the standard runner for every build. See ALPHA22_RELEASE.md.

## Alpha 3 additions

Suite 3.0.0 has 23 production cases plus MODEL-01. REASON-01 through REASON-06 evaluate physiological explanations, contextual follow-ups, cross-database interactions, nursing monitoring and toxicity mechanism. AGENT-01 requires actual synthesis, not just a tool-plan marker. All accepted generated answers require manual REVIEW, even if the structural markers pass. Reports include the actual final model protocol output, evidence IDs, thinking mode, lookup trace, and pass count; no raw reasoning block is intentionally exported. The shared production agent loop is also tested with scripted model outputs against SQLite fixtures. Preserve these tests and continue adding new cases with future releases. See ALPHA3_RELEASE.md.

## Alpha 4 additions

Suite 4.0.0 retains prior test IDs and adds REASON-07 through REASON-13 plus IV-06. The Quick suite retains complete selected conversation groups; Full includes all production cases and MODEL-01. Reports identify the selected mode and expected count. Claim review output, supporting source quotes, coverage and diagnostics are included. Coverage measures same-model review outcomes, not clinical correctness. Use independently reviewed cases to evaluate calibration before interpreting confidence as probability. See ALPHA4_RELEASE.md for limits and the 8192-token default.

## Alpha 4.1 hotfix

Suite 4.1.0 adds CTX-01 to both suites; 33 full checks. The check compares configured context with saved preference (Auto accepts 1024 or 2048), not actual backend capacity. Existing cases retained.
