import java.util.Properties

plugins { id("com.android.application") }

android {
    namespace = "fr.shadeleo.petvalues.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "fr.shadeleo.petvalues"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "0.2.2"
    }
    // « -Pperso » glisse pet.bd et les images de ce PC dans l'app. Cette version-là ne doit jamais être partagée.
    if (providers.gradleProperty("perso").isPresent) sourceSets["main"].assets.srcDir(rootProject.file("build/perso"))
    // La clé reste hors du projet. Sans elle, la version finale est signée avec la clé de développement du PC.
    val keys = File(System.getProperty("user.home"), ".values-adopt-me")
    val secret = File(keys, "cle.properties")
    if (secret.exists()) signingConfigs.create("app") {
        val password = Properties().apply { secret.inputStream().use(::load) }.getProperty("motDePasse")
        storeFile = File(keys, "android.jks"); storePassword = password; keyAlias = "values"; keyPassword = password
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation(project(":core")) }
