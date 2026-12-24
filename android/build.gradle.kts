import java.util.Properties

plugins { id("com.android.application") }

android {
    namespace = "fr.shadeleo.petvalues.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "fr.shadeleo.petvalues"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.5.0"
    }
    // Les values et les images sont dans l'app, prises dans la même archive que pour le PC.
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("values").get().asFile)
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

val values = tasks.register<Sync>("values") {
    from(zipTree(rootProject.file("Values-Adopt-Me-donnees.zip")))
    into(layout.buildDirectory.dir("values/base"))
}
tasks.named("preBuild") { dependsOn(values) }
