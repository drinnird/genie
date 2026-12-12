# GenieX Medical 2.0 alpha

Based on the working Alpha 1.1 source. Source release, not a compiled APK. Existing Android application ID `com.geniex.demo`, noBackupFilesDir/medical_library_v1, database names and schema are retained. The native GenieX 0.4.0 binding, model loader, context policy, and CPU/GPU/NPU selection remain unchanged except for removing unreachable general-chat code and collecting completion profile metrics.

## Install

Use the existing GitHub Actions repository and workflow, replacing its source with this project. The workflow builds/lints Android and sets a monotonically increasing version code from the same repository's run number. Use the same signing key as Alpha 1.1 and install in place. Save the existing chat before updating; do not uninstall or clear storage. If signature or version differs, stop and resolve that before uninstalling. The original databases and converted medical library do not need reconversion. The fixed Windows database preparation script is retained. Keep proprietary medical databases out of GitHub.

## Changes

- Removed unreachable web/API server, lecture/transcript processor, image attachment UI, general chat streaming UI and several Markdown/LaTeX dependencies. Native VLM/runtime compatibility code is retained intentionally; no speculative native acceleration changes.
- Lazy per-library vocabulary indexes; cache invalidated after successful import; exact medication identity still required for IV and interactions. Phrase-ranked suggestions. Repeated IV field reads consolidated into one batch; interaction membership query shared between candidates; monograph labels ranked before fetching selected bodies.
- Compact source-derived summaries and expandable evidence; clickable local source/topic actions. Full displayed summary, retrieved evidence excerpts and diagnostics included in Save Chat / Save & Clear. Original records remain accessible by ID. Long excerpts and large result sets are bounded and labeled; source file is unchanged.
- Per-session medical topic/evidence state, conservative medication follow-ups, author-to-record matching in the active IV results, explicit ambiguity prompts. State is cleared on Clear Chat, import or process restart. Model/backend restarts require saving the chat first.
- Toxicology intent is prioritized, no routine dosing substitution. Exact local source-key links in retained raw HTML may resolve toxicology references. Unknown link formats, unavailable content, and external links are not guessed or fetched. Urgent poison-center guidance for suspected overdose. Raw code labels and interaction exceptions/dependencies remain conservative.
- Calculator names and selected aliases route directly; reference only, no embedded scripts or patient calculations.
- Bounded model tool plan for explicitly matched, low-risk educational topics (at most two extra independent exact-topic lookups). Strict JSON allowlist. Other direct queries skip inference; general overview can use validated excerpt selection. Unrestricted free-form paraphrase is intentionally not accepted: prior Qwen tests showed clinically important attribution errors, and semantic entailment validation is not solved. This is extractive conversation with deterministic summaries, not full autonomous medical reasoning. Tool support is not yet a general 14-tool agent.
- Performance controls measure retrieval/evidence processing, inference elapsed time, selection validation, end-to-end time and SDK completion token statistics if inference actually runs. No backend utilization or peak RAM measurement, and no phone speed benchmark yet.

## Suggested device regression tests

Start with CPU + NPU hybrid and 8192 context as previously used. Save and clear between test groups; preserve continuity within follow-up pairs.

1. Y-site compatibility of vancomycin and cefepime (confirm exact salts; no substitution).
2. Y-site compatibility of Vancomycin hydrochloride and Cefepime hydrochloride (expect 8 records; expand evidence).
3. Why did the Ross study find incompatibility? (immediately after 2; expect record 7346233 and not assessed chemical stability).
4. compare IV records 6286821 7346233 (20 vs 40 mg/mL cefepime, 5 vs 5 vancomycin, preserve chemical outcome).
5. Admixture Vancomycin hydrochloride and Cefepime hydrochloride (expect 6 records).
6. What is the mechanism of action of metoprolol?
7. What should I monitor for this medication? (immediately after 6; expect monitoring section).
8. Explain heart failure (prioritize complete phrase; choose Heart failure in adults; substantive The Basics section).
9. Acetaminophen overdose toxicity (linked content only if available; otherwise unresolved cross-reference, never therapeutic dose substitution).
10. Creatinine clearance (calculator references even without keyword).
11. Check interactions between warfarin and amiodarone (specific record 15239; generic-excluded candidate 14066 audit only).
12. Tap performance, expand evidence, then Save & Clear and verify complete exported text.

## Verification and limits

Desktop repository compilation with minimal Android stubs and real SQLite queries via a Python bridge passed 18 synthetic checks (IV batch, Ross follow-up, physical/chemical comparison, monograph ranking, monitoring follow-up, exact and unresolved toxicology links, phrase ranking, disease evidence, calculator routing, bounded tool plan validation, punctuation-sensitive comparison). This does not validate Android UI, actual NPU execution, proprietary link formats, exhaustive interactions, or clinical reliability. The local environment has no Android SDK/Gradle, so the final Android APK must be built and tested through the existing workflow. No private medical database or real extracted clinical record is bundled. This release is not a clinical decision-support system validated for administration or dosing.
