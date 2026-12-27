// TASK-KMP: single Gradle build for the client/ui multiplatform modules and the thin
// Android application. The reusable debug drawer is a pinned composite build from its
// standalone repository (see ../third_party/debugdrawer).
// (api = TS, cli = its own Kotlin build — both are sibling dirs, intentionally NOT
// included here.)
pluginManagement {
  repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
  }
}

// Shipyard Deploy Gradle plugin (dev-build distribution). The plugin is not published
// to any Maven repository, so it joins as a composite build when the sibling checkout
// exists (override with -PshipyardDeployPluginDir) and is simply absent otherwise — CI
// and fresh clones build without it. androidApp applies it from the buildscript
// classpath only when this include happened; a `plugins { id(...) }` request would fail
// resolution whenever the checkout is missing.
val shipyardPluginDir = file(
  (extra.properties["shipyardDeployPluginDir"] as String?)
    ?: "${System.getProperty("user.home")}/workspace/shipyard-deploy/gradle-plugin",
)
if (shipyardPluginDir.resolve("settings.gradle.kts").isFile) includeBuild(shipyardPluginDir)

// Match the pinned DebugDrawer build. An explicit SDK checkout also enables
// the SWIP adapter for offline cross-repo compatibility checks.
val swipSourcePath = providers.gradleProperty("swipSourcePath").orNull
swipSourcePath?.let { includeBuild(it) }

dependencyResolutionManagement {
  repositories {
    google()
    mavenCentral()
    // SWIP and SloopWorks design tokens (private GitHub Packages).
    // Local dev: gpr.user/gpr.token in ~/.gradle/gradle.properties (read:packages PAT).
    // CI: SLOOPWORKS_PACKAGES_TOKEN secret.
    mapOf(
      "https://maven.pkg.github.com/SloopWorks/swip" to "works.sloop.swip",
      "https://maven.pkg.github.com/SloopWorks/sloopworks-ui" to "com.sloopworks.ui",
    ).forEach { (pkgUrl, publishedGroup) ->
      maven {
        url = uri(pkgUrl)
        content { includeGroup(publishedGroup) }
        credentials {
          username = System.getenv("GITHUB_ACTOR") ?: providers.gradleProperty("gpr.user").orNull ?: ""
          password = System.getenv("SLOOPWORKS_PACKAGES_TOKEN") ?: providers.gradleProperty("gpr.token").orNull ?: ""
        }
      }
    }
  }
}

rootProject.name = "dayfold-apps"
include(":client", ":ui", ":androidApp", ":swip-wiring")

val debugDrawerBuild = file("../third_party/debugdrawer")
check(debugDrawerBuild.resolve("settings.gradle.kts").isFile) {
  "Shared DebugDrawer is not initialized. Run: git submodule update --init third_party/debugdrawer"
}
includeBuild(debugDrawerBuild) {
  dependencySubstitution {
    substitute(module("com.sloopworks.debugdrawer:debugdrawer")).using(project(":debugdrawer"))
    substitute(module("com.sloopworks.debugdrawer:debugdrawer-noop")).using(project(":debugdrawer-noop"))
    substitute(module("com.sloopworks.debugdrawer:debugdrawer-redux")).using(project(":debugdrawer-redux"))
    substitute(module("com.sloopworks.debugdrawer:debugdrawer-swip")).using(project(":debugdrawer-swip"))
  }
}
