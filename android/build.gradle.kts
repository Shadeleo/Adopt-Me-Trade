plugins { id("com.android.application") }

android {
    namespace = "fr.shadeleo.petvalues.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "fr.shadeleo.petvalues"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }
    // « -Pperso » glisse pet.bd et les images de ce PC dans l'app. Cette version-là ne doit jamais être partagée.
    if (providers.gradleProperty("perso").isPresent) sourceSets["main"].assets.srcDir(rootProject.file("build/perso"))
    // Pas de clé de magasin : l'app s'installe directement, signée avec la clé de développement de ce PC.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":core")) }
