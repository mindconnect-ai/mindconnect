package ai.mindconnect.workflow.admin.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;

/**
 * The frames of a workflow run's stream as a client reads them, pinned: one line per kind of frame, in the
 * envelope and with the mapper the controller writes them with. The golden file is the contract with clients;
 * it changes only with the wire format.
 */
class WorkflowFrameWireFormatTest {

    private final ObjectMapper mapper = WorkflowObjectMapperFactory.create(new JsonMapperFactory(List.of()));

    @Test
    void every_frame_is_written_as_the_golden_file_holds() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(line("step running", WorkflowFrame.Step.of("wait", "halt", WorkflowFrame.State.RUNNING, null)));
        lines.add(line("step finished", WorkflowFrame.Step.of("wait", "halt", WorkflowFrame.State.FINISHED, null)));
        lines.add(line("step error", WorkflowFrame.Step.of("compute", "script", WorkflowFrame.State.ERROR, "boom")));
        lines.add(line("result", WorkflowFrame.Result.of(
                new WorkflowApiController.RunResult("halted", "r1", null, null))));
        lines.add(line("result error", WorkflowFrame.Result.of(
                new WorkflowApiController.RunResult("error", null, null, "boom"))));

        assertThat(String.join("\n", lines) + "\n").isEqualTo(golden());
    }

    private String line(String kind, WorkflowFrame frame) throws IOException {
        return kind + ": " + new WorkflowFrame.Envelope(frame).toJson(mapper);
    }

    private static String golden() throws IOException {
        try (InputStream in = WorkflowFrameWireFormatTest.class.getResourceAsStream("/workflow-frame-wire-format.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
