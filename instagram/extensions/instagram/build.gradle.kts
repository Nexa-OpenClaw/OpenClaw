dependencies {
    compileOnly(libs.annotation)
    compileOnly(libs.kotlin.stdlib)
}

extension {
    name = "extensions/instagram.mpe"
}

android {
    namespace = "app.custom.instagram.extension.instagram"

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
