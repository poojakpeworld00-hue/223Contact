# Ads port: reference call → target call

Package `com.contacts.phone.sms.call.blocker.ads`. Config keys, events, pacing and RC format are the reference's (`docs/remote_config/`).
In a Fragment: `owner` = `viewLifecycleOwner`, `container` = an empty `FrameLayout`/`LinearLayout` slot in the layout (the slot clears it, keeps it GONE while there is no ad, and destroys the ad with the view lifecycle; calling again refills it). `activity` = `requireActivity()`.
Debug builds without Firebase read `res/raw/debug_ad_config.json` (Google test units). Release: no RC blob = no ads.

| Reference | Target | From a Fragment |
|---|---|---|
| `ScreenBanner(screen)` | `AdSlots.screenBanner(owner, container, screen)` | `AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, "Settings")` in `onViewCreated` |
| `ScreenNative(screen, type, defaultType)` | `AdSlots.screenNative(owner, container, screen, type = null, defaultType = "mid")` | `AdSlots.screenNative(viewLifecycleOwner, b.adSlot, "Detail")` |
| `OnboardingSlot(page, slot)` | `AdSlots.onboardingSlot(owner, container, page, "top_slot" \| "bottom_slot")` | pages: `language`, `onb_1`..`onb_4`, `overlay`, `default_caller` |
| `OnboardingPreload(page)` | `AdSlots.onboardingPreload(context, page)` | once in `onViewCreated` |
| `onboardingContinue(c, page)` | `AdSlots.onboardingContinue(c, page)` | `Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), page), "onb_$page", "onboarding") { Nav.firstRunNext(this, R.id.x) }` |
| `AfterCallAd(kind, nativeId, bannerId, maxH)` | `AdSlots.afterCallAd(owner, container, kind, nativeId, bannerId, maxH)` | AfterCallActivity: `owner = this` (activity) |
| `UninstallNative(page)` | `AdSlots.uninstallNative(owner, container, page)` | pages: `language`, `sorry`, `reason`, `progress`, `thanks` (map the 3 uninstall fragments to these) |
| `uninstallNext(activity, page, then)` | `AdSlots.uninstallNext(activity, page) { … }` | on the page's Continue |
| `uninstallPreload(c, page)` | `AdSlots.uninstallPreload(c, page)` (`null` = before the first page) | uninstallNative already calls it |
| `UninstallFlow.next(c, page)` | `AdSlots.uninstallPageAfter(c, page)` | page order from RC `uninstall_flow.type` |
| `prefetchFirstNative(c)` | `AdSlots.prefetchFirstNative(c)` | splash, after `Ads.start` |
| `Modifier.hideWithKeyboard()` | `AdSlots.hideWithKeyboard(view)` | on a bottom-pinned slot container |
| `nativeSlotOn(screen)` | `AdSlots.nativeSlotOn(c, screen)` | |
| `Ads.start(activity)` | same | splash `onViewCreated` (MainActivity already calls it when the splash is skipped). Fetches RC, ingests, realtime listener, UMP consent, MobileAds, preload |
| `Ads.loadSplash(activity)` / `splashLoaded {}` / `splash(activity) {}` | same | splash: `Ads.start` → `Ads.loadSplash` → `Ads.splashLoaded { … }` → after permissions `Ads.splash(requireActivity()) { Nav.firstRunNext(this, null) }` |
| `Ads.whenReadyOnce {}` | same | |
| `Ads.click(activity, screen) { }` | same | wrap the navigation: `Ads.click(requireActivity(), "Settings") { Nav.open(this, R.id.x) }` |
| `Ads.back(activity, screen) { }` | same | `requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) { Ads.back(requireActivity(), "Detail") { Nav.back(this@Frag) } }` |
| `Ads.flow(activity, flow, scope, placement) { }` | same | |
| `Ads.online(c)` | same (internal) | |
| `Ads.privacyOptionsRequired(c)` / `showPrivacyOptions(activity)` | same | Settings row visibility / click |
| `Ads.ready` (StateFlow) | same | |
| `Rewarded.show(activity, id, placement) { Result }`, `Rewarded.on(c)`, `Rewarded.preload(c)` | same | |
| `AdFree.tiers / active / until / sessionsLeft / progress(c, tier) / watch(activity, tier) { n } / offered / blocks` | same (`Freemium.kt`) | AdFreeFragment: `val tier = AdFree.tiers(ctx)[i]`; ring = `AdFree.progress(ctx, tier)` / `tier.rewards`; Watch → `AdFree.watch(requireActivity(), tier) { render() }`; enable when `AdFree.sessionsLeft(ctx) > 0`; status from `AdFree.active` / `until`; Settings row visible when `AdFree.offered(ctx)` |
| `InAppReview.ask(activity)` | same | after a finished main task |
| `InAppUpdate.check(activity)` / `resume(activity)` | same | Home `onViewCreated` / `onResume` |
| `AdScreenActivity`, `HouseAds`, `Revenue`, `AdConfig` | same | used by the above |
