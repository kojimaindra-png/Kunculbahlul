plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.musehub.android"
    compileSdk = 34

    defaultConfig {
        // v1.2: applicationId SENGAJA beda dari v1.1 (com.musehub.android),
        // supaya v1.2 ter-install sebagai aplikasi terpisah ("MuseHub
        // Studio") di samping v1.1 — tidak perlu uninstall v1.1 dan tidak
        // kena konflik tanda tangan debug ("package conflicts"). Namespace
        // (paket kode Kotlin) tetap com.musehub.android; yang menentukan
        // identitas install di Android hanyalah applicationId ini.
        // Konsekuensi: aplikasi baru ini datanya kosong — akun & login
        // harus ditambahkan lagi dari nol di aplikasi ini. v1.1 tidak
        // tersentuh dan datanya tetap di sana.
        applicationId = "com.musehub.studio"
        // minSdk 28: WebView.setDataDirectorySuffix() (kunci isolasi sesi
        // per slot akun) baru tersedia mulai API 28.
        minSdk = 28
        targetSdk = 34
        versionCode = 3
        versionName = "1.2.0-room"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
}
