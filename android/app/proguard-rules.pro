# ProGuard rules for NewPipeExtractor (from its README). They only take effect
# if a build type enables minification; the debug build does not minify.
# Rules for NewPipeExtractor
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
