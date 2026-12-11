// Google Play build only: the in-app rating prompt (src/play/java/.../review/ReviewPrompter.kt), which needs
// Google Play's proprietary review library. app/build.gradle.kts applies this file unless the build is FOSS
// (-Pcrossdrop.foss, or this file is missing); the FOSS build uses a no-op ReviewPrompter from src/foss/java.
// F-Droid's recipe deletes this file and src/play, so no Google code or coordinates are left in the tree it scans.

// android.sourceSets.main.java.srcDir("src/play/java"), spelled dynamically: a script applied with apply(from = …)
// is compiled without the Android plugin's types.
extensions.getByName("android").withGroovyBuilder {
    getProperty("sourceSets").withGroovyBuilder {
        "getByName"("main")!!.withGroovyBuilder { getProperty("java").withGroovyBuilder { "srcDir"("src/play/java") } }
    }
}

dependencies {
    // Asked rarely, after transfers that worked; see core/review/ReviewPolicy.
    "implementation"("com.google.android.play:review:2.0.2")
}
