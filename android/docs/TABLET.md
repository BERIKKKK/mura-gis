# Mura GIS Android — планшет режимі

Шешім (2026-11-29): **бір қолданба, бір жоба, бейімделгіш интерфейс** — бөлек APK, бөлек `applicationId` не product flavor жоқ.
Деректер, дерекқор, синхрондау, жаңарту арнасы (`android/v*`) — телефон мен планшетке ортақ.

| | Телефон | Планшет |
|---|---|---|
| Модульдер | Ескерткіштер (+ өзге нысандар) → Маршруттар | Ескерткіштер → Маршруттар → **Қорғау аймағы** → **Жоспар** (кезеңімен) |
| Android функциялары (навигация, трек, офлайн карталар, жол табу, синхрондау) | ✔ | ✔ |
| Плагиндер | — | Плагин жүйесі **жоқ**; біздің плагиндердің функционалы — кіріктірілген (төменде) |
| Паспорттау | — | — (жасалмайды) |

## Планшетті анықтау

`Configuration.smallestScreenWidthDp ≥ 600` (`ui/Tablet.kt` → `isTablet()`): экран бұрылса да өзгермейді, split-screen-де
терезе тарылса — телефон интерфейсі. Телефонда жаңа модульдердің батырмалары, беттері, карта қабаттары **көрсетілмейді**;
деректері (мыс. `.gpkg` жобасындағы `zones` қабаты) жоғалмайды — дерекқорда сақталып, экспортта қайта жазылады.

## Интерфейс

- Бөлек модульдер жолағы **жоқ** (функциялар қайталанбауы үшін, пайдаланушы сынағынан кейін алынды): **Қорғау аймағы** мен
  **Жоспар** — астыңғы құралдар жолағында (Мәзір · Дәлдеу · Жазу · Маршрут · Қорғау аймағы · Жоспар · Қабаттар).
  Ескерткіштер/Маршруттар тізімдері — «Мәзір» арқылы; планшетте мәзір беттері толық экран емес, **бүйір панель** (420 dp).
- Қорғау аймағы — бүйір панель + картадағы аймақ қабаттары (`MapController.setZones`).
- Навигация, трек жазу, 5 батырмалы панель — телефондағыдай (жолақ оларды жаппайды).

## Кезеңдер

| # | Жұмыс | Күйі |
|---|---|---|
| 0 | Ережелер: `CLAUDE.md`, `docs/ROADMAP.md`, осы файл | ✔ |
| 1 | Планшет қабығы: бүйір панель, модульдер астыңғы жолақта | ✔ (құрылғыда тексерілуі керек) |
| 2 | Қорғау аймағы: аумақ нүктелері, аймақтарды есептеу, № 86 бұйрық ережелері, заңға сәйкестік, сақтау, `.gpkg` `zones` қабаты, GeoJSON экспорт/импорт | ✔ негізі (`core/zones/`) |
| 2а | Кіріктірілген: **НИПД GeoJSON экспорты** (`nipd-exporter` плагинінен) | ✔ |
| 2б | Қорғау аймағының құжаттары: DOCX (сызба суретімен), PNG сызба, бірнеше ескерткіштің біріктірілген құжаты | ✔ (`core/zones/ZoneDoc.kt`, `map/ZoneScheme.kt`) |
| 2в | Кіріктірілген: **қаулымен атау сәйкестендіру** (`decree-matcher`): DOCX және мәтіні бар PDF, «Ресми тізімнен» ұсыныстары (ескерткіш терезесі, қорғау аймағы) | ✔ |
| 2г | Шекара нүктелерін картада сүйреп жылжыту | ✔ |
| 2д | Дәл өлшемді тіктөртбұрыш / шаршы | ✔ |
| 2е | Белгілермен синхрондау (`core/zones/ZoneMarkSync.kt`, кросс-тест `ZoneMarkSyncTest`) | ✔ |
| 2ж | Өлшеу құралдары: сызғыш (ұзындығы, азимуты), циркуль; нүктелерге магниттелу | ✔ (desktop-тағы сызықтарға магниттелу мен перпендикуляр, көп кесінді — жоқ) |
| 3а | Жоспар — деректер: нысандар, баптаулар, жағдаят (`core/plan/PlanData.kt`, LocalStore схема 6, `.gpkg` қабаттары; телефонда да сақталады) | ✔ |
| 3б | Жоспар — планшет: ескерткіш таңдау, нысандар (қорған, кесене, құлпытас…; шеңбер/эллипс/тіктөртбұрыш/еркін контур), баптаулар, карта | ✔ |
| 3в | Жоспар — парақ және PDF: desktop-тағы `sheet.js` WebView-да (жалпы, жеке, біріктірілген), Android басып шығару → PDF | ✔ |
| 3в′ | Жоспар — жағдаят белгілерін өңдеу (`PlanData.cleanFeature` = `main/plans.js`, кросс-тест `plan-clean`) | ✔ |
| 3в″ | Жоспар — мұрттар, елді мекенге бағыттауыш (`PlanGeo.inverse` = `src/plan/geo.js`, кросс-тест `plan-inverse`), «Өзге нысандарды» қосу | ✔ |
| 3г | Жоспар — импорт (DXF/CSV, CRS/TIN), экспликация баптаулары | келесі (деректері сақталады, парақта шығады) |
| 4 | Аймақтарды/жоспарларды синхрондау — desktop-та да синхрондалмайды; қосылса `engine.js` және `SyncEngine.kt` бірге | шешім керек |

## Desktop ↔ Android сәйкестігі

| Desktop | Android | Кросс-тест |
|---|---|---|
| `src/qorgau/app.js` → `computeZones`, `centerOffset`, `offsetRing`, `nwIndex`, `checkLegal`, `legalDistance` | `core/zones/ZoneGeometry.kt`, `ZoneLegal.kt` | `ZonesCompatTest` ↔ `desktop-compat.mjs zones` (desktop кодының өзі `node:vm`-да) |
| `main/store.js` → `Store.clean`, жазба `{ id, name, name_ru, district, fields, pts, custom?, mark_id?, created_*, updated_* }` | `core/zones/ZoneRecord.kt` (`ZoneRecords.clean`) | `ZonesCompatTest.desktopAcceptsAndroidZones` |
| `main/gpkg.js` → `zones` қабаты (бағандар + `props` — толық жазба) | `core/gpkg/MuraProject.kt` → `writeZones` / `readZones` | `ZonesCompatTest` |
| `src/qorgau/app.js` → `geojson()` (аймақтар экспорты), `parseZonesGeojson()` (импорт) | `core/zones/ZoneGeoJson.kt` | `ZonesCompatTest` |
| `src/qorgau/app.js` → genitive, genitiveRu, locative, infoFrom, docText(Ru), sectionXml, coordTableXml, packDocx; `src/js/regions.js` → ru, ruCase | `core/zones/ZoneDoc.kt` (сызба суреті — `app/.../map/ZoneScheme.kt`, renderScheme тәсілімен) | `ZoneDocCompatTest` ↔ `desktop-compat.mjs zone-doc` (мәтін мен XML таңбасына дейін) |
| `main/plans.js` (cleanObject, cleanPlan, cleanExpl, cleanPaper), `main/plan-geom.js`; `main/gpkg.js` → plan_objects, plans, plan_features | `core/plan/PlanData.kt`, `MuraProject.readPlanLayer/writePlanLayer` | `PlanDataTest` ↔ `plan-clean`; `PlanGpkgTest` ↔ `plan-gpkg` |
| `src/plan/sheet.js`, `geo.js` (парақ — SVG) + `plan.js` → exportPdf | `app/src/main/assets/plan/` — **өзгертілмеген көшірмелер** + `plan-bridge.js`; ctx — `core/plan/PlanSheetCtx.kt`; WebView — `app/.../plan/SheetEngine.kt` | `PlanSheetTest` ↔ `plan-sheet` (көпір мен desktop бірдей HTML) |
| `plugin-sdk/examples/nipd-exporter` + `config/nipd-schema.json` | `core/zones/NipdExport.kt` (схема — `app/src/main/assets/nipd/nipd-schema.json`, көшірме) | `NipdExportTest` |
| `plugin-sdk/examples/decree-matcher` (`lib/files.js`, `decree.js`, `match.js` + `main.js`-тегі жүктеу/ұсыныс) | `app/src/main/assets/decree/` — талдағыштардың **өзгертілмеген көшірмесі** + `bridge.js`; жасырын WebView-да орындалады (`decree/DecreeEngine.kt`), сақтау — `decree/DecreeStore.kt` (плагиндегі пішім) | `DecreeCompatTest` ↔ `desktop-compat.mjs decree` (плагиннің өзімен: сақталатын жазба, ұсыныстар; DecompressionStream-сіз де) |

Ереже: desktop-тағы есептеу логикасы өзгерсе — Kotlin көшірмесі де (және керісінше); кросс-тест екеуін салыстырады.
`src/plan/sheet.js` не `geo.js` өзгерсе — `cp src/plan/{sheet,geo}.js android/app/src/main/assets/plan/` (`PlanSheetTest` ескертеді).
`decree-matcher/lib/*.js` өзгерсе — `cp plugin-sdk/examples/decree-matcher/lib/*.js android/app/src/main/assets/decree/`
(`DecreeCompatTest.assetCopiesMatchPlugin` ескі көшірмеде құлайды). Ортақ JS тек WebView-да, желісіз және файлдық қатынассыз орындалады.
Android жасаған `zones` жазбасы desktop-та ашылып, `Store.clean`-нен өтуі керек.

## Деректер

- Дерекқор схемасы 5: `zones` кестесі (тек қосымша; ескі дерекқор өзгермейді). Жазба — desktop пішімі JSON түрінде
  (`fields`, `pts`, `custom`) + `mark_id`, `project_id`, уақыт/автор бағандары.
- Ескерткішпен байланыс — тек `mark_id` (атрибуттар көшірілмейді; тек құжатқа «сол кездегі күй» ретінде `fields`).
- `.gpkg` жобасын импорттағанда `zones` қабаты телефонда да оқылып сақталады (көрсетілмейді), экспортта қайта жазылады.
