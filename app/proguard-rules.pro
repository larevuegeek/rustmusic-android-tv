# kotlinx.serialization : garder les sérialiseurs générés des modèles de l'API
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keepclassmembers @kotlinx.serialization.Serializable class dev.rustmusic.android.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.rustmusic.android.**$$serializer { *; }

# Retrofit : interfaces de service
-keep,allowobfuscation,allowshrinking interface dev.rustmusic.android.data.RustMusicApi
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
