# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class app.sonata.n4ta.** {
    *** Companion;
}
-keepclasseswithmembers class app.sonata.n4ta.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.sonata.n4ta.**$$serializer { *; }

# Media3 optional extensions referenced reflectively
-dontwarn androidx.media3.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
