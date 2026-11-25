// Trosic — :app dependency ADDITION for P1 (appends to the dependencies block).
// Co-ordinates per innertubex README (verified 2026-11-23); keep tags pinned.

dependencies {
    // ── YouTube no-login streaming (GPL-3.0 — see Playbook §8 before distribution) ──
    implementation("com.github.MetrolistGroup.innertubex:innertubex:v0.13.1")
    implementation("com.github.MetrolistGroup.quackjs:quackjs:0.1.4")

    // Media3 stays on Trosic's existing versions — innertubex does not dictate player stack.
    // No faraday dependency: the registry is fetched at runtime (see BLUEPRINT §0).
}
