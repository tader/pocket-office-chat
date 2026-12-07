plugins { id("com.android.application") }
android {
 namespace="nl.tader.humanchat";compileSdk=36
 defaultConfig { testInstrumentationRunner="nl.tader.humanchat.ChatNativeChecks";applicationId="nl.tader.pocketoffice.chat"; minSdk=27;targetSdk=36
  versionCode=providers.gradleProperty("pocketVersionCode").map(String::toInt).getOrElse(1)
  versionName=providers.gradleProperty("pocketVersionName").getOrElse("0.1.0")
 }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17;targetCompatibility=JavaVersion.VERSION_17 }
 val signingStore=providers.environmentVariable("POCKET_SIGNING_STORE").orNull
 if(signingStore!=null){
  signingConfigs { create("ciRelease") {storeFile=file(signingStore);storePassword=providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get();keyAlias=providers.environmentVariable("ANDROID_KEY_ALIAS").get();keyPassword=providers.environmentVariable("ANDROID_KEY_PASSWORD").get()} }
  buildTypes.getByName("release").signingConfig=signingConfigs.getByName("ciRelease")
 }
}
dependencies { implementation(project(":chat"));implementation(project(":toolkit"));implementation(project(":handoff")) }
