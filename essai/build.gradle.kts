// Un faux jeu pour les essais sur appareil simulé. Il n'est jamais publié, et la version finale de l'app l'ignore.
plugins { id("com.android.application") }

android {
    namespace = "fr.shadeleo.petvalues.essai"
    compileSdk = 36
    defaultConfig { applicationId = namespace; minSdk = 30; targetSdk = 34; versionCode = 1; versionName = "1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
