import java.util.Properties

plugins { id("com.android.application") }

android {
    namespace = "fr.shadeleo.petvalues.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "fr.shadeleo.petvalues"
        minSdk = 30
        targetSdk = 36
        versionCode = 11
        versionName = "0.6.0"
    }
    // Les values et les images sont dans l'app, prises dans la même archive que pour le PC.
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("values").get().asFile)
    // La clé reste hors du projet. Sans elle, la version finale n'est pas signée : elle ne peut pas être installée.
    val keys = File(System.getProperty("user.home"), ".values-adopt-me")
    val secret = File(keys, "cle.properties")
    if (secret.exists()) signingConfigs.create("app") {
        val password = Properties().apply { secret.inputStream().use(::load) }.getProperty("motDePasse")
        storeFile = File(keys, "android.jks"); storePassword = password; keyAlias = "values"; keyPassword = password
    }
    // Version finale : code réduit et accéléré, sans les parties inutiles.
    buildTypes { release {
        signingConfig = signingConfigs.findByName("app")
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
    }
        // La version finale, avec le faux jeu en plus de Roblox : pour l'essayer telle qu'elle sera, jamais publiée.
        create("verification") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets["verification"].kotlin.srcDir("src/debug/kotlin")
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
