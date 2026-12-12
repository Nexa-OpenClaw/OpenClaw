patches {
    about {
        name = "Instagram Customization"
        description = "Personal Morphe patches for Instagram."
        source = "https://github.com/Nexa-OpenClaw/instagram"
        author = "Nexa-OpenClaw"
        license = "GNU General Public License v3.0"
    }
}

dependencies {
    compileOnly(libs.morphe.patcher)
    implementation(libs.gson)
    implementation(libs.guava)
    compileOnly(project(":patches:stub"))
}
