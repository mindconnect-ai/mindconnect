package ai.mindconnect.plugin.setting;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The keys a component of a {@link SettingPrefix} record was set under before, asked after its
 * unnamed key: an installation that still sets the old key keeps working and is told once to move.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface Formerly {

    String[] value();
}
