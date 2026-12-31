package re.neotamia.config

/** Test annotations, nested so that their simple names do not shadow the imports of this package. */
object TestAnnotations {
    /** A runtime, field-targeted annotation whose simple name is `Nullable`, as the rule reads it. */
    @Target(AnnotationTarget.FIELD)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class Nullable
}
