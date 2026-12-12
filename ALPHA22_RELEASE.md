# GenieX Medical 2.2 alpha — knowledge engine and conversational synthesis

Install as an in-place update using the same GitHub Actions repository and signing key; version name 2.2-alpha. Save current chat first. The original five database formats, path, model loader, inference backends, context settings and save/export features are unchanged. No original database reconversion required.

## Optional local index (recommended)

Use the existing prepared `medical_import/medical-monographs.db` on your Windows PC. Copy `tools/build_knowledge_index.py` to the existing `genietest` folder. In PowerShell:

```
python -m pip install numpy scikit-learn
python .\build_knowledge_index.py .\medical_import\medical-monographs.db --output .\medical_import\medical-knowledge.db
```

For lexical/relationship only, add `--lexical-only` (standard library only). It refuses to overwrite an existing output. The optional sixth file contains FTS4 token indexes, source identities, exact local HTML-link edges, same-title shared-global-ID candidates, and optional quantized 48-dimensional latent-semantic TF-IDF/SVD vectors. This is not a neural embedding model or medically curated causal knowledge graph. The index stores bounded unique search tokens rather than raw clinical paragraphs. It does not modify the original database. Rebuild after each monograph update; do not share the index publicly because it derives from proprietary material. Copy only `medical-knowledge.db` to the phone and import it through Medical library; the original five imported databases remain. The app checks the source database size and rechecks matching section revision; rebuild whenever the source changes. The app still runs without this file; it will not claim semantic retrieval in that case. Actual index size, time, relevance and Android FTS compatibility on the full private library remain unmeasured.

Discovery uses exact titles, indexed terms, FTS4 keyword hits and a small cached latent-vector candidate set. The sidecar is never the source of clinical text: supplemental evidence is reloaded from the installed monograph using exact section ID, source key, label and revision. Relationship edges are discovery hints, not inferred medical facts. `search medical heart failure` and `related topics Acetaminophen` expose candidate discovery. Educational questions can retrieve bounded extra evidence; explicit multi-topic questions retain the existing allowlisted planner (up to two extra topic lookups), not arbitrary SQL or uncontrolled autonomous tools. No neural embeddings or comprehensive cross-database causal graph are implemented.

## Conversation behavior

With a loaded model, low-risk educational questions now request a real Qwen-generated explanation, not just excerpt IDs. The answer is labeled AI educational explanation; original native findings and sources remain expandable. Each paragraph must cite an offered evidence index, remapped to a real section ID. Structural validation rejects unknown/missing citations, numerical clinical prose, obvious instruction patterns and malformed output; any failure uses the original source response. These checks do not prove entailment or reliably detect every risky question. Dosing, interactions, IV findings, overdose, and other recognized high-risk paths stay deterministic. Do not use the app for clinical administration decisions. The app buffers the generated answer until structural validation completes; no unvalidated token streaming is displayed. Follow-up rephrasing reuses prior sources; explicit topic switches use the new topic. Broad adult disease overview queries may default to the adult patient-education reference, with alternatives still available. Professional disease information may not exist in this library.

Lexi-Tox ranks Mechanism of Toxicity, Clinical Presentation, Diagnosis and other substantive sections ahead of bibliographies. Exact-title Lexi-Tox matches are labeled, not treated as proven link identities; unresolved references remain visible. Full original content remains accessible by section ID. Treatment protocols are not validated. Database and patient-specific calculations are still reference only.

## Automatic testing

Use gear > Run regression tests > Save report. The original cases are retained (TOPIC-01 expected output changes to adult overview), plus synthesis, rephrasing and optional index checks. The model-enabled tests now demand actual accepted synthesis rather than native-only responses. `REVIEW` is required for generated semantic claims. Run with the stock Qwen first (hybrid, 8192). Save reports before switching model. Existing in-app save & clear retained. Desktop tests: `bash tests/medical/run_alpha2.sh` (Kotlin/JVM stubs, real SQLite via Python, numpy/scikit-learn for the optional index test). Full Android build and actual NPU/hybrid execution are unverified here.

## Training

See `training/README.md`. The included seed data and BF16 LoRA starter only test the app's evidence/tool protocol; neither clinical training nor any GPU training was executed. Do not train on proprietary records without permission. No model weights included. Keep the stock model until comparative evaluation.
