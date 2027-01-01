package re.neotamia.config;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Tells which fields night-config may replace or ignore on read (research R28 of spec 002): the value the
 * file gives there is not necessarily the value the field receives, so the validation never refuses it and
 * leaves the verdict to night-config's own read (the backstop reports what it refuses).
 */
final class ReadOverrides {
    private ReadOverrides() {}

    /**
     * Whether night-config may replace or ignore the value the file gives for a field: a read skip
     * ({@code @SerdeSkipDeserializingIf}) of any condition but {@code IS_MISSING} alone, a conditional
     * {@code @SerdeSkip} (it applies on read too), or a read-phase {@code @SerdeDefault} of any condition but
     * {@code IS_MISSING} alone; standalone or inside {@code @SerdeConfig}.
     *
     * @param field the model field
     * @return true when the value of the file may not be the value of the field
     */
    static boolean mayReplace(@NotNull Field field) {
        final List<SerdeSkipDeserializingIf> readSkips = new ArrayList<>();
        final List<SerdeSkip> skips = new ArrayList<>();
        final List<SerdeDefault> defaults = new ArrayList<>(List.of(field.getAnnotationsByType(SerdeDefault.class)));
        final SerdeSkipDeserializingIf readSkip = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (readSkip != null) readSkips.add(readSkip);
        final SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null) skips.add(skip);
        final SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            readSkips.addAll(List.of(config.skipDeserializingIf()));
            skips.addAll(List.of(config.skip()));
            defaults.addAll(List.of(config.defaults()));
        }
        for (final SerdeSkipDeserializingIf each : readSkips)
            for (final SerdeSkipDeserializingIf.SkipDeIf condition : each.value())
                if (condition != SerdeSkipDeserializingIf.SkipDeIf.IS_MISSING) return true;
        for (final SerdeSkip each : skips)
            for (final SerdeSkip.SkipIf condition : each.value()) if (condition != SerdeSkip.SkipIf.ALWAYS) return true;
        for (final SerdeDefault each : defaults) {
            if (each.phase() == SerdePhase.SERIALIZING) continue;
            for (final SerdeDefault.WhenValue when : each.whenValue()) if (when != SerdeDefault.WhenValue.IS_MISSING) return true;
        }
        return false;
    }
}
