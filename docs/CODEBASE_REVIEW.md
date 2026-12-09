# Tech_source codebase review

Reviewed on 30 October 2026 against commit `04724ba` (`fix(printer): add Android 11 package queries, Bluetooth auto-connect, and dual-driver printing`).

The repository implements BilliPoP, a restaurant billing/POS application with inventory and procurement, kitchen and delivery operations, administration, and an Android wrapper. It contains substantial connected functionality, but the current source has security, financial correctness, stock consistency, and incomplete integration issues that prevent treating it as a finished production system.

This is a source review, not a certification of the deployed service. “Present” means implementation and relevant API/UI wiring were found; it does not mean that the workflow passed a runtime or hardware test. “Partial” means meaningful implementation exists but a material gap remains. “Stub” means the current behavior is demonstration or placeholder logic.

## Review scope and evidence limits

- Inspected the React routes, API wrapper, all application areas, Spring controllers/services/models/repositories, authentication and authorization, tenancy scaffolding, Android printing bridge, tests, deployment files, and project notes.
- Source inventory: 15 backend controllers, 117 HTTP mapping declarations, 6 services, 34 model/DTO files, 30 repositories, and 33 frontend TypeScript/TSX files. Counts describe source structure, not delivered features.
- Four backend test classes contain 19 test methods: eight stock-receiving tests, six invoice-verification tests, four vendor-deletion tests, and one application-context test. No frontend application test suite or test script was found. Android tests are generated examples.
- Frontend dependencies are not installed. Java/Maven are unavailable on PATH, and Docker has no running engine. Builds, automated tests, application execution, and physical printer behavior were therefore not verified.
- No requests were made to production services and no remote data was changed. Root scripts such as `run_inventory_tests.js` and `wipe_modules.js` target remote services and can mutate data; they were inspected rather than executed.
- `INVENTORY_TEST_TRACE_AND_ERRORS.md` describes a remote deployment on 26 October 2026. Its advanced-endpoint 404s do not describe the current source: alerts, auto-POs, transfers, audits, barcodes, and invoice attachments now have implementation. Deployment parity remains unverified.
- `docs/project_scope.md:553` labels itself “Draft for Review.” Its multi-industry catalog is proposed scope, not evidence that every listed capability is an agreed requirement or implemented feature.

## Architecture and principal workflows

| Layer | Existing implementation |
|---|---|
| Web UI | React 19, TypeScript, Vite, HashRouter; restaurant and master-admin screens |
| Backend | Java 17, Spring Boot 4.1 as declared in `pom.xml`, Spring MVC, Spring Security, JPA/Hibernate |
| Database | PostgreSQL; company ownership fields and selected branch filters |
| Authentication | BCrypt passwords, signed access JWTs, database-backed device/refresh sessions, email OTP |
| Native app | Capacitor Android project with Java printing bridge, iMin SDK and Bluetooth paths |
| Integrations | UrbanPiper-style inbound orders/rider/status handlers and outbound status HTTP calls |
| Deployment | Dockerfiles, PostgreSQL/Redis/EMQX Compose services, GHCR publishing, optional Portainer webhook |

Redis and EMQX are declared as containers, but no application Redis or MQTT integration was found. Schema-per-tenant classes exist, but request-based tenant resolution is not connected. Most actual isolation currently depends on controller queries and company fields.

The intended stock workflow is: vendor -> purchase order -> goods receipt -> ingredient balance/batch/ledger -> recipe -> POS order -> ingredient deduction -> kitchen/delivery -> billing/reporting. Creating a PO or defining a recipe does not itself consume or receive stock. Receiving increases stock; POS submission consumes recipe ingredients; cancellation attempts restoration. Several paths bypass this shared logic, as detailed below.

## What is implemented, by module

| Module | Present behavior | Status and remaining work | Principal evidence |
|---|---|---|---|
| Authentication | Password login, email OTP, Google login route, device challenge, one-hour JWT, seven-day refresh session, OTP password change | Partial: Google token authenticity is not verified; OTPs lack expiry; session lifecycle needs hardening | `controller/AuthController.java:52,95,176,200,212,234,265`; `service/OtpService.java:19` |
| Device control | First two devices auto-approved; third-device OTP; later devices await approval; company limit bypass | Present, but admin authorization is missing and device limits are per email | `AuthController.java:111`; `AdminController.java:32` |
| Client provisioning | Company CRUD, branding, business/legal metadata, restaurant setup, initial admin account and branches | Present; provisioning is not one atomic transaction, suspension is not enforced during login | `AdminController.java:109,138,216` |
| Roles/modules | Role creation, navigation module CRUD, module assignment, stored read/write/delete privileges | Partial: permissions do not enforce backend access; fallback/auto-grant logic restores removed modules | `AdminController.java:262,282,289`; `MenuController.java:42`; frontend `MasterLayout.tsx:68,101` |
| Menu management | Dish/category CRUD, prices, images, specials, discounts, availability | Present; description persistence is incomplete, and advanced modifiers, combos and pricing tiers were not found | `PosController.java:629,661,669,689` |
| Tables/floors | Layout configuration, table names/capacity/status and floor views | Present at company level; tables have no branch association | `PosController.java:71`; `model/RestaurantTable.java:20`; frontend `FloorTableLayout.tsx` |
| POS/orders | Dine-in, takeaway, delivery, cart, parked orders, table association, notes, checkout, receipt/KOT generation | Partial: client-controlled totals, inadequate input validation, false offline success, no real payment verification | `PosController.java:211`; frontend `Orders.tsx:935,972,1089` |
| Kitchen/KDS | Order display, polling, kitchen state changes, cancellation, delivery preparation/readiness | Present; no event-driven KDS transport or durable station routing found | `PosController.java:388`; frontend `Kitchen.tsx` |
| Delivery | Customer/contact/address, staff assignment, estimates, preparation/dispatch/delivery lifecycle, dispatch printing | Present; no live GPS, routing engine or driver app found | `PosController.java:263,452,495,574`; frontend `DeliveryManagement.tsx:134`; `Orders.tsx:2684` |
| Billing/history | Completed invoices, receipt reprints, cash/card/UPI/aggregator summaries, tax/discount fields | Partial: method labels are not confirmed payments; EOD close is unfinished | frontend `Billing.tsx:21,65,185,350`; `PosService.java:79` |
| Raw materials | Ingredient CRUD, unit, balance, unit cost, reorder/par levels, storage zone, preferred vendor, barcode | Present; creation does not consistently set branch and several mutations lack ownership checks | `InventoryController.java:110,126,202,258,1047`; frontend `RawMaterials.tsx` |
| Stock ledger/overview | Initial, receipt, sale, waste and adjustment entries; valuation and low-stock/expiry summaries | Present; not every stock-changing path uses the ledger and batch balances are not depleted | `InventoryController.java:265,286,331`; `InventoryService.java:132` |
| Vendors | Contact/address/GST details, CRUD, outstanding balance | Present; no later settlement workflow, and deletion removes purchase history | `VendorController.java:38,45,63,81` |
| Procurement/GRN | PO creation/list/filter/cancel; partial/full receiving; invoice/date/payment data; receipts, batch creation, stock updates | Present; mixed-unit receiving and verification/idempotency gaps need correction | `PurchaseController.java:67,99,201,276`; `InventoryService.java:287` |
| Supplier invoice upload | PDF/JPG/PNG upload, download/view, URL/base64 attachments | Present; access controls, upload durability and authorization require work | `PurchaseController.java:320,400,427`; frontend `Purchases.tsx:347` |
| Invoice extraction/verification | Extraction and comparison endpoints plus UI | Partial/stub: sample invoice logic and raw-byte regex; no real OCR or external supplier/IRP verification | `InvoiceParserService.java:45,50,179`; `PurchaseController.java:466,486` |
| Recipes/costing | Dish recipes, ingredient quantities, supported unit conversion, food cost, margin and maximum servings | Present; quantity validation, historical recipe snapshots and analytics contracts need work | `RecipeController.java:38,48,81`; `InventoryService.java:82,132` |
| Waste | Quantity/unit, reason/staff/date, financial loss, stock deduction, ledger, date filtering | Present; input/ownership/negative-stock checks are incomplete | `WasteController.java:37,48,59,110` |
| Reorder alerts/auto-PO | Low-stock and expiry alerts; user-triggered draft POs grouped by vendor | Present; repeated generation ignores open POs; no scheduled replenishment/provider sending | `InventoryController.java:384,456`; `RawMaterials.tsx:77,123` |
| Branch transfers | Create, dispatch and receive; ledger entries; destination-tagged batches; UI actions | Partial: source/destination use the same ingredient balance; transitions are replayable | `InventoryController.java:754,761,812,856` |
| Stock audits | Count sheets, physical counts/reasons, reconcile balances and ledger | Partial: no replay/state guard; snapshot-based reconciliation can overwrite newer stock | `InventoryController.java:916,923,972` |
| Inventory analytics | Food-cost variance and menu-engineering calculations and tabs | Partial/broken wiring: movement type and response shape mismatches | `InventoryController.java:552,650`; `Recipes.tsx:204,208,489,638` |
| Sales reports/analytics | Date filters, completed-order sales, items, tax summary, CSV, seven-day trend, branch comparisons | Present as browser-side aggregation; dashboard uses different and unreliable revenue rules | frontend `Reports.tsx:11`; `Analytics.tsx:22`; `Dashboard.tsx:184,252` |
| Staff | Employee list/add/edit, salary metadata, dated shifts, attendance | Present; payroll calculation, payslips, leave and staff login/privilege administration were not found | `StaffController.java:36,43,67,85,96,123`; frontend `Staff.tsx:18` |
| Branch administration | Branch list/add/edit, contact details, aggregator identifiers/credentials/flags | Partial: branch separation is inconsistent across tables, settings, dashboard, stock and purchasing | `BranchController.java:35`; frontend `Branches.tsx:12` |
| Aggregators | Incoming orders, rider/status callbacks, outbound status calls, configurable IDs/credentials, order simulator | Partial: unsigned callbacks, duplicates, unsafe fallback mapping, stock bypass and unreliable retries | `UrbanPiperWebhookController.java:20`; `UrbanPiperService.java:36`; `AggregatorController.java:40,187` |
| Store/account settings | Address/GST/default tax/discount/footer/hours, UPI QR, company profile, OTP password change | Present; storing a QR is not UPI payment confirmation | `SettingsController.java:24,55,63`; frontend `Settings.tsx:5`; `AccountSettingsModal.tsx:21` |
| Printing | Receipt/KOT formatting, printer configuration, browser BLE, Android Bluetooth, iMin SDK, HTML/system-print fallback | Partial: actual hardware unverified, Wi-Fi transport is a success-reporting stub, native completion reporting is incomplete | frontend `PrinterContext.tsx:73,147,275,296,309`; Android `MainActivity.java:101` |
| Public/QR ordering | Tenant name/logo lookup, local menu/cart display | Stub: six hardcoded dishes; no real menu, checkout, payment or order submission | frontend `ClientPortal.tsx:14,28,133` |
| Reservations | Create/seat/cancel UI and table-status changes | Partial: reservation data exists only in browser localStorage | frontend `Orders.tsx:187,214` |
| Documents/support/hybrid | Navigation entries and screens | Placeholder modules with no working configure action | frontend `App.tsx:59`; `PlaceholderModule.tsx:28` |
| SaaS subscriptions | Subscription and plan entities | Scaffolding only: no subscription service/controller, charging or entitlement lifecycle found | `model/CompanySubscription.java`; `model/SubscriptionPlan.java` |

Backend evidence paths above are relative to `tech_backend-files/src/main/java/com/tech/source/`; frontend evidence is under `tech_frontend-files/src/` unless explicitly marked Android.

## Production blockers and correctness findings

### 1. Authentication and authorization

**Google login accepts decoded claims without authenticating the token.** `AuthController.java:212–230` decodes the JWT payload and trusts its email; it does not verify signature, issuer, audience, expiry or email verification. That email is then used to issue an application session. This is a critical authentication defect.

**Authenticated users can reach master-admin APIs.** `security/SecurityConfig.java:41–50` permits selected public routes and otherwise requires only authentication. `config/JwtRequestFilter.java:47` creates authentication with an empty authority list. No method-security guards or admin checks were found in `AdminController`. Its company deletion, module changes and device approvals are therefore not restricted to the master-admin role by the reviewed backend.

**Object ownership is not consistently enforced.** Concrete examples include ingredient deletion (`InventoryController.java:260`), adjustments (`:296`), waste ingredient lookup (`WasteController.java:59,110`), recipe ingredient references (`RecipeController.java:64`), transfer/audit lookups (`InventoryController.java:818,862,978`), POS dish/branch references (`PosController.java:247,335`), dish availability (`:661`) and printer deletion (`SettingsController.java:99`). Vendor/PO filters can bypass company-scoped queries (`PurchaseController.java:73`; `InventoryController.java:91`). Multiple controllers default to the first company when no company is resolved.

**Credentials and OTP handling need correction.** Database/mail credentials and JWT signing material are committed in configuration/source; the initializer also contains a default privileged credential. Values are intentionally not repeated here. Move them into managed configuration and rotate exposed values. `OtpService.java:19,61,69` keeps OTPs in local memory without expiry or attempt tracking and prints codes in logs. A per-process/IP auth rate limit exists, but it does not supply OTP expiry or multi-instance storage. Refresh token rotation/revocation and server logout were not found; password change does not invalidate existing sessions. Company `isActive` is stored but not enforced in reviewed login/session paths.

**Feature entitlement is not reliable.** `MenuController.java:61` auto-grants modules for empty privileges or admin roles, `DataInitializer.java:157` grants missing menus on startup, and `:206` re-enables standard menus. Frontend `MasterLayout.tsx:68,101` restores missing modules. The menu endpoint also accepts an email path rather than deriving the target user from the caller. Stored privileges and navigation visibility therefore do not establish access control.

**Tenant schema isolation is unfinished.** `multitenancy/TenantContext.java` has no caller setting the current tenant; no Hibernate tenant registration or request tenant filter was found. The schema-creating `AdminService` is not used by the active provisioning controller. Treat the application as using incomplete company-scoped row filtering, not completed schema-per-tenant isolation.

### 2. Financial correctness and checkout

**The server does not calculate the authoritative bill.** `PosController.java:223–227` accepts submitted total/tax/discount amounts. Individual dish prices are loaded, but no final recalculation/reconciliation occurs. Quantities at `:342` lack positive bounds. Unknown dishes can be omitted while the submitted total remains. Frontend `Orders.tsx:972` also omits the computed discount field from the submitted order.

**Payments are recorded as labels, not confirmed transactions.** The active controller does not persist `PaymentTransaction`. The only transaction write found is in unused `PosService.java:79–85`, explicitly assuming immediate success. There is no connected payment gateway verification, split tender, refund, chargeback or settlement workflow. Cash/Card/UPI selections and a saved UPI QR must not be mistaken for payment confirmation.

**Failed checkout can appear successful.** `Orders.tsx:1003` throws for any unsuccessful response; `:1089` catches it as offline success, stores a local record, prints and clears the cart. This includes server business/authorization errors. Only ten recent local orders are retained (`:935`), with no durable replay/sync queue found. A printed receipt can therefore have no corresponding database order, stock deduction, report or KDS ticket.

**Cash closing is unfinished.** `Billing.tsx:186` reads nonexistent `purchase.orderDate` instead of the model's `createdAt`; it then assumes full purchase totals were cash spent (`:194`). Partial/vendor payment methods are ignored. “Close Register for the Day” has no handler (`:350`), and counted cash is component state. Opening floats, register sessions, persisted closings and reconciliation approval are absent.

**Dashboard metrics do not consistently mean paid sales.** `RestaurantController.java:89` counts non-cancelled/non-voided orders, including parked/unpaid ones; non-takeaway channels can be counted as dine-in. Frontend `Dashboard.tsx:184` prioritizes cached records over newer API records, and `:252` sums cached/recent amounts without a date filter and takes the maximum against server metrics. Cache keys are not partitioned by company/branch. Reports and Analytics use completed-order filtering, so displayed totals can disagree.

### 3. Inventory integrity

**Order and stock changes are not one transaction.** `PosController.java:358–365` saves an order before stock deduction and swallows deduction exceptions. Order flags supply basic sequential duplicate protection, but no database locking/versioning was found to make competing requests safe. Sales and waste can produce negative stock. Negative sale/waste quantities can increase stock.

**Transfers do not maintain separate branch balances.** Dispatch and receipt mutate the same ingredient row (`InventoryController.java:826,872`), while destination information is attached to a batch. Repeated dispatch/receive repeats stock changes; receiving before dispatch is not prevented. Received quantities are assumed rather than taken from a partial-receipt payload. Ingredient and PO creation also omit branch assignment despite branch-filtered reads.

**Batch/expiry support stops short of FIFO/FEFO.** Batch creation exists, but no sale/waste/adjustment path decrements batch current quantities. Ingredient totals and batch totals can diverge, expiry/availability summaries become stale, and valuation uses the ingredient's current cost rather than actual consumed batches.

**Receiving has unit and validation gaps.** `InventoryService.java:375` validates in the PO-line unit, but `:423,458` increments received quantity in ingredient base units; unit cost is applied without corresponding conversion (`:430,477`). Unknown conversions silently retain the numeric quantity (`:82`). The receiving service can add an ingredient absent from the PO (`:355`) and does not require the separate invoice-verification step. Duplicate invoice rejection during actual receiving is scoped to a PO, whereas the optional verification route uses vendor scope.

**Reversals are not historical snapshots.** Cancellation restoration recalculates from the current recipe (`InventoryService.java:198`). Editing the recipe after a sale can restore a different amount. Physical audit reconciliation uses the original count-sheet snapshot while overwriting current stock (`InventoryController.java:1000,1015`), so replaying reconciliation after newer activity can reset balances.

**Inventory analytics have two independent defects.** Variance reads movement types `ORDER_DEDUCTION`/`WASTE`, but writers emit `SALE_CONSUMPTION`/`WASTE_DEDUCTION` (`InventoryController.java:587`; `InventoryService.java:166`; `WasteController.java:118`). In addition, variance/matrix response fields do not match what `Recipes.tsx:204,208,489,638` expects. Results can be empty or zero despite successful requests.

**Vendor deletion removes financial history.** `VendorController.java:102–111` deletes associated receipts and purchase orders while stock balances remain. Prefer archival or a controlled reversal/retention policy. No later vendor settlement, credit-note or purchase-return flow was found. Auto-PO generation also does not consider existing open POs and can repeat drafts.

### 4. External integrations, uploads and printing

**Aggregator callbacks are unsigned and not idempotent.** `SecurityConfig.java:48` exposes webhook routes publicly, and no signature check was found. `UrbanPiperService.java:223–227` accepts an empty external order ID and uses substring matching, which can select an unrelated order for cancellation. Unknown outlets/items fall back to the first branch/dish. Duplicate external orders receive timestamp-suffixed new numbers and consume stock again (`:82`).

**Aggregator stock changes bypass the common stock service.** Both webhook implementations directly subtract recipe quantities without unit conversion, ledger entries or the deducted flag. Later cancellation restoration sees a false flag and can skip restoration. Outbound HTTP calls exist, but a durable retry/outbox mechanism does not. `@Async` is present without async enablement and internal self-calls bypass proxy execution. The item-availability sync method has no caller. These are integration code paths, not proven live Swiggy/Zomato connectivity.

**Invoice extraction and “verification” overstate capability.** `InvoiceParserService.java:50–158` returns fixed sample data for recognized Zepto filenames/content. Generic extraction decodes raw bytes as text, lacks PDF/image OCR, invents a taxable-amount ratio and supplies no parsed items. Verification performs local comparisons; no external supplier/IRP verification request was found. Matching previously entered invoice details can mark a document verified.

**Invoice files need durable storage and access control.** The application writes to relative `uploads/invoices` (`application.properties:24`), but the API service has no upload volume in Compose. Files can be lost when containers are replaced. Download routes are explicitly public (`SecurityConfig.java:46`), and filename-based access is not a tenant authorization model. Upload and attachment routes exist; durable private document storage remains work to complete.

**Wi-Fi printing is a stub.** `PrinterContext.tsx:73–84` reports reachability after a delay. `:296–301` reports dispatch without sending bytes. This branch precedes native printing and can consume the job without printing. BLE/native Bluetooth/iMin paths do contain transport code, but native `printRawEscPos` returns before completion and lacks a reliable job result (`MainActivity.java:101–166`). Android permissions are declared, but no runtime permission request implementation was found. Device-level acceptance tests remain necessary.

**Environment switching is broken.** `api.ts:5–6` checks for the old hostname while replacing a different hostname. Most pages and login use hardcoded production URLs, so `VITE_API_BASE_URL` does not consistently redirect requests. Only relative API URLs and token-refresh calls reliably use the configured base. This complicates safe staging/local verification.

## Features not found, and proposed scope

The following are absent from the reviewed implementation or represented only by scaffolding. Whether each should be built depends on the intended product scope.

| Area | Not found or still to complete |
|---|---|
| Payment/billing | Verified online payments, split payments, tips, refund/credit notes, payment reconciliation, durable register close |
| Restaurant menu | Modifier groups, combos, scheduled seasonal menus, multiple price tiers |
| Customers | Customer master/history portal, loyalty points, membership tiers, feedback system |
| QR/customer ordering | Live menu, cart checkout, order/payment submission, table/session association |
| Reservations | Backend persistence, multi-device synchronization, conflict prevention and calendar |
| Inventory | Actual FIFO/FEFO depletion, correct branch balances, safe transfer/audit state transitions, purchase returns and vendor settlement |
| Automation | Scheduled reordering/alerts, report delivery, durable integration jobs/retries |
| Staff/HR | Payroll computation, payslips, leave approvals, full staff access management |
| Finance | General ledger/journals, bank reconciliation, formal accounts payable/receivable, financial statements |
| Documents/support | Working compliance document module and ticketing/support workflow |
| SaaS | Subscription lifecycle, recurring charging, enforced entitlements, reliable tenant suspension and isolation |
| AI | Forecasting, voice ordering, menu recommendations, fraud detection, predictive analytics; invoice demo code is not a completed AI platform |
| Other industries | Hotel PMS, software project/SDLC modules, hardware BOM/production/IoT, eCommerce and hybrid ERP workflows listed in the draft scope |

## Tests, delivery and maintainability

- Existing unit tests provide a useful starting point for stock receiving and invoice/vendor behavior. They do not establish complete billing coverage.
- Some invoice tests target stale behavior: `InvoiceVerificationTest.java:131` stubs the old PO-based duplicate lookup while the controller uses vendor scope (`PurchaseController.java:520`); the test at `:231` expects `UNVERIFIED` while current source returns `INVALID` (`controller :690`). These are source-level mismatches, not a claimed executed test failure.
- No automated coverage was found for bill recalculation, actual payment outcomes, checkout retry/recovery, kitchen/delivery transitions, aggregator duplicates/signatures, cross-company access, branch balances, transfer/audit replay, batch depletion or recipe changes during cancellation.
- The API Dockerfile runs Maven with `-DskipTests`. CI publishes images and optionally calls Portainer but has no test/lint/security/health verification gate. Tags use `latest`; no release/rollback procedure is documented in the reviewed files.
- PostgreSQL and Redis have volumes. API uploads do not. No healthchecks, application readiness checks, backup/restore jobs or restore verification are defined in the reviewed Compose/workflow files. External operational systems, if any, were not inspected.
- Schema management uses `ddl-auto=update` and startup SQL repairs in `DataInitializer`; no versioned Flyway/Liquibase migration set was found. Startup also changes navigation/permissions, which can overwrite administrator configuration.
- The standalone Nginx configuration references `tech_source`/`tech_source_api`, which differ from current Compose service names; it is not mounted by that Compose file. Treat it as an unverified/stale deployment artifact.
- Admin “active devices” is derived from table counts; health/latency/database/socket values are static (`pages/admin/Dashboard.tsx:60,290`). No application telemetry backend supports those displayed values.
- The frontend README is still a Vite template. A practical local setup guide, environment-variable example, API contract, workflow/status definitions, payment semantics, hardware compatibility matrix and operational runbook are missing.
- Large React pages and substantial controller-contained business logic make it easy for UI/API contracts and stock rules to diverge. Unused `PosService`/`AdminService` contain behavior different from active controllers. Shared typed contracts and one transactional service per business workflow would reduce that drift.

## Recommended completion order

| Priority | Concrete work | Evidence required before closing |
|---|---|---|
| P0 | Verify Google tokens; enforce admin and per-object company authorization; remove first-company fallbacks; protect signed webhook access; rotate committed credentials | Negative authentication tests, role tests, cross-company tests and signed/unsigned webhook cases |
| P0 | Make server totals authoritative; validate positive quantities and allowed state changes; ensure payment status reflects actual collection | Known invoice calculations, invalid input rejection and verified payment/retry cases |
| P0 | Make order/stock updates atomic; stop converting API rejection into offline success; add durable idempotency and sync if offline sales are required | Failed order leaves no partial stock; repeated request makes one sale; offline recovery creates exactly one order |
| P0 | Correct branch stock/transfer balances and transition guards; make aggregator retries safe and route them through common stock logic | Two-branch balances, repeated/out-of-order transfer calls and repeated webhook tests |
| P1 | Repair unit/cost conversions, cancellation snapshots, audit reconciliation, FIFO/FEFO and stock analytics contracts | Mixed-unit receiving, recipe-change reversal, concurrent/replayed reconciliation and batch-to-ledger agreement |
| P1 | Complete payment transactions, cash closing, supplier settlement/returns; unify paid-sales reporting | Persisted register close, partial supplier settlement, refund/reversal and matching dashboard/report totals |
| P1 | Implement real invoice parsing; describe local checks accurately; make uploads private and durable; implement Wi-Fi printing or disable its false-success path | Real PDF/image fixtures, authorized file access after redeploy, and observed printer results |
| P1 | Fix base URL handling, create local/test configuration, align stale tests and add CI verification before image publication | Local frontend/backend target the test environment; relevant automated checks pass before deployment |
| P2 | Complete public ordering/reservations/documents/support, staff access administration and SaaS entitlements as selected | Multi-device workflows, persisted records, authorization and customer-facing acceptance cases |
| P2 | Add selected advanced restaurant, AI or multi-industry modules from an agreed backlog | Explicit scope and acceptance criteria for each module |

No meaningful overall completion percentage can be justified from the repository alone: the draft scope spans many products, and visible screens include both complete CRUD and demonstration behavior. The useful current assessment is that the restaurant operational core is substantial, while secure access, trustworthy money/stock records, integration reliability and several advertised workflows remain unfinished.

## Follow-up: POS table occupancy fix

Following the baseline review, the reported automatic table-availability issue was fixed in source. Completed dine-in checkout previously sent a second request setting the table to Free immediately after the backend marked it Occupied. Both completed and parked dine-in orders now retain Occupied status until staff explicitly use Mark Free; Reserved tables become Occupied when seated/ordered, and additional orders for an occupied seating remain allowed.

Order creation and table occupation now share a transaction through `OrderPlacementService`; invalid or foreign-restaurant table IDs are rejected. POS applies the server-returned table status, refreshes on focus/branch changes, and preserves the cart when a dine-in submission is rejected or cannot be confirmed. Explicit table changes update local state only after a successful server response. This addresses the dine-in error fallback; other offline-order limitations described in the baseline remain.

Validation for this follow-up: frontend production build passed; lint passed with warnings; all 17 targeted table/controller/service regression cases passed, including transaction rollback, completed/parked checkout, kitchen completion, invalid table selection and explicit release. A Java runtime was located in Android Studio after the baseline review. These checks do not establish deployed or physical-device behavior.
