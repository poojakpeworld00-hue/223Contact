# Implementation guide (read fully before writing code)

Project: /Users/pooja/Documents/Pooja_Apps/12_Dec/223_Contacts — Kotlin + XML layouts + ViewBinding + MVVM, **no Compose**.
Package `com.contacts.phone.sms.call.blocker`. minSdk 26. Build:
`cd /Users/pooja/Documents/Pooja_Apps/12_Dec/223_Contacts && JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleDebug -q`
Other builders work in parallel on other packages: if a build error is in a file you do not own, ignore it and retry later; NEVER edit files you do not own.

## The spec = Claude Design (authoritative, replicate 1:1)
- `design/readable/<Screen>.txt` = light artboard, `design/readable/Dk<Screen>.txt` = dark artboard (same layout, dark colours). Raw sources `design/<Screen>.dc.html`.
- Artboards are 390×844 CSS px. **1 CSS px = 1dp (sizes) = 1sp (font-size)**. No status bar is drawn: the artboard top = just below the system status bar (use `applySystemBars`). Fixed-bottom elements sit above the nav bar.
- `[ICON @drawable/ic_xxx NNdp]` = vector icon already in res/drawable (stroke icons, tint them with `app:tint`/`imageTintList` = the CSS `color` of the parent). Missing/custom SVG illustrations (flags, gauges, rings, art): draw them yourself (vector drawable from the SVG path in the .dc.html, or a custom View).
- `MANROPE;` = Manrope font. Otherwise Inter. Text styles: `@style/T.I400/I500/I600/I700` (Inter weights), `T.M600/M700/M800` (Manrope). Always set textSize, color, letterSpacing (em → value as-is, e.g. -.03em → -0.03), lineHeight (`android:lineHeight` sp) as in CSS. Use `android:includeFontPadding="false"` for tight line-height text.
- Animations: CSS keyframes are in `design/readable/_shared_keyframes.css` and `_keyframes_<Screen>.css`; class names in the HTML (e.g. `class="floaty"`, `up d3`, `obRise`) refer to them. Reproduce each one with the same duration, delay, easing, direction, iteration (use KF below). Also `:active` press states (`press="true"`), transitions on toggles, tab changes etc.

## Colours: ALWAYS use tokens, never hex in layouts (dark mode switches automatically via values-night)
Light → token: #F4F7FB ground, #FFFFFF surface, #EEF2F8 raised, #0B1B2E text, #5B6B7F text2, #7A889A text3, #E2E8F1 line, #0A6CDB primary/link/hero, #0A84FF azure, #E6F0FD soft, #0A5BC0 on_soft, #D92D3A danger, #FDECEC danger_soft, #B4202C on_danger_soft, #E8A100 amber, #FFF3D6 amber_soft, #7A4A00 on_amber, #E5484D badge, #9DC3F3 soft_line, card_stroke (transparent light / #243042 dark border on cards), av_{blue,purple,amber,pink,teal,green}_{bg,fg}, grad_a/b/c, white, white16 (rgba(255,255,255,.16)), scrim.
Compare the light file with its Dk file to pick the token whose dark value matches (values-night/colors.xml). If a colour pair has no token, add it to YOUR OWN `res/values/colors_<group>.xml` + `res/values-night/colors_<group>.xml` (prefix names with your group). Do not edit shared colors.xml/styles.xml/strings.xml/box_styles.xml/attrs.xml/themes.xml.
Shared strings in res/values/box_styles.xml: gradients `@string/grad_brand` (135deg brand), `@string/grad_onb_hero`; shadows `@string/sh_card sh_dock sh_pill sh_hero sh_cta sh_dialog sh_thumb sh_menu` (all have night variants). Add your own gradient/shadow strings (with night variants) in your own files when the design uses others.

## Widget toolkit (ui/widget) — CSS boxes in XML
`Box` (LinearLayout; `app:gap`), `BoxFrame` (FrameLayout), `BoxText` (TextView), `BoxView`, `BoxImage` — all accept:
`app:bg="@color/surface"`, `app:gradient="linear:135:#3AA0FF@0,#0A84FF@0.42,#0A5BC0@1"` or `@string/grad_brand` (also `radial:cx,cy,r:...`), `app:radius="22dp"`, `app:radii="tl tr br bl"` (dp), `app:pill="true"`, `app:oval="true"`, `app:stroke="@color/line"`, `app:strokeW="1dp"`, `app:dash`, `app:shadow="@string/sh_card"` (real blur, drawn outside bounds — parents need clipChildren=false or padding), `app:press="true"` (scale .97/120ms like :active), `app:clip="true"`.
`view.painter()?.fill = color` changes the fill at runtime. `DesignSwitch` = the 50×30 iOS-like switch (setChecked(on, animate), onChange).
KF keyframes (ui/widget/KF.kt): `view.kf(5000) { ease = Ease.easeInOut; delay = 300; repeat = true; alpha(0f to 0f, .08f to 1f); ty(0f to 0f, .5f to -8f, 1f to 0f); scale(...); rot(...); tx(...); bg(0f to c1, 1f to c2) }` — dp translations, CSS-like per-segment easing, auto start on attach / cancel on detach, respects animator-off. Negative CSS animation-delay → start offset: use `anim.currentPlayTime = ms` on the returned ValueAnimator after start (or post). `view.up(delayMs)` = fade/rise entrance. `Ease.out` = cubic-bezier(.2,.8,.2,1), `Ease.pop`, `Ease.ease`, etc. Add a PathInterpolator for any other cubic-bezier.

## App plumbing
- Navigation: `res/navigation/nav_graph.xml` (already has every destination; do not edit it — ask the lead in your final report if you need a change). `Nav.open(fragment, R.id.x, args)`, `Nav.reset(...)`, `Nav.back(fragment)`, args helpers `Nav.home(tab, missed)`, `Nav.detail(id)`, `Nav.lookup(number)`, `Nav.language(onboarding)`; tabs `Nav.TAB_KEYPAD/RECENTS/CONTACTS/BLOCKED`; onboarding `Nav.firstRunNext(fragment, R.id.current)`.
- ViewModels already ported (read them): ui/home/HomeViewModel, ui/detail/DetailViewModel, ui/lookup/LookupViewModel (+LookupStore), ui/settings/SettingsViewModel, ui/callerid/CallerIdViewModel, ui/onboarding/LanguageViewModel, ui/uninstall/UninstallViewModel. Get one with `private val vm by appViewModel { HomeViewModel(...) }` (see ui/common/Vm.kt; the lambda runs on AppContainer, read di/AppContainer.kt). Collect StateFlow with `viewLifecycleOwner.lifecycleScope.launch { repeatOnLifecycle(STARTED) { vm.state.collect { render(it) } } }`.
- Helpers: ui/common/Perms (permission arrays/checks), Intents (call, sms, whatsapp, share, save, edit, rate…), Avatar.tint(ctx, name) → (bg, fg), initials(), duration(), callTime(), flag(region), View.applySystemBars(top, bottom), data/local/SettingsStore & BlockStore, ui/block/CallBlocking.
- Shared block surfaces: `BlockUi.confirmBlock(fragment, name, number) { … }` and `BlockUi.addToBlocked(fragment)` (ui/block/BlockUi.kt, built by the Blocked group — call them, don't re-build them).
- Behaviour reference (old app, different look; use ONLY for behaviour/data flow, not visuals): /Users/pooja/Documents/Pooja_Apps/12_Dec/Contact12_Green/app/src/main/java/com/contacts/callerid/number/lookup (Compose) and an earlier XML port /Users/pooja/Documents/Pooja_Apps/12_Dec/Contact12_Green/_xml_attempt.
- Lists: RecyclerView + ListAdapter + item layouts with ViewBinding. Grouped list cards: r22 surface card, sh_card shadow + card_stroke, inset dividers (line colour, margin-left as design).
- Strings: put user-visible text in YOUR OWN `res/values/strings_<group>.xml` (prefix names `<group>_`). Text exactly as in the design.
- Layout/resource names must be prefixed with your group (e.g. `onb_`, `home_`, `blk_`, `det_`, `lk_`, `set_`, `call_`) so groups never collide.
- Dark/light: the app follows the system (and the in-app theme setting in SettingsStore). Verify both via Dk files.
- Ads in the design (e.g. *PermAd screens, ad slots): render the design's ad placeholder exactly as drawn (static) — there is no ad SDK.

## Quality bar
Do not redesign, simplify, skip, or approximate anything: every element, spacing, radius, shadow, colour, font, icon, state and animation of your artboards must match. Wire real behaviour (data from the ViewModels, clicks, navigation, permissions, empty/loading/error states). Finish with a clean build of your part.
