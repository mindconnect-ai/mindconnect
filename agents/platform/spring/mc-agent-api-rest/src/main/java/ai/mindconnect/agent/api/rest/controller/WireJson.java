package ai.mindconnect.agent.api.rest.controller;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.EnumFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * The JSON of the REST API: the host's, but every enum value is written in lower snake case
 * ({@code needs_approval}) and read in either case. Only what goes over HTTP is written so: the stores keep the
 * host's mapper, so what they hold — and every installation's data — stays as it is. Here beside the controllers,
 * which read and write with it, so that they need nothing of the auto-configuration that creates them.
 */
public final class WireJson {

    private WireJson() {
    }

    public static ObjectMapper of(ObjectMapper host) {
        if (host instanceof JsonMapper json) {
            return json.rebuild().enable(EnumFeature.WRITE_ENUMS_TO_LOWERCASE)
                    .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS).build();
        }
        return host.copy().configure(EnumFeature.WRITE_ENUMS_TO_LOWERCASE, true)
                .configure(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS, true);
    }
}
