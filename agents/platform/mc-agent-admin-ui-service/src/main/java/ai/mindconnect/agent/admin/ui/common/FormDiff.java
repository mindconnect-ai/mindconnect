package ai.mindconnect.agent.admin.ui.common;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiFieldGroup;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

/**
 * Shared by the admin edit forms: which fields the user changed, the sent values compared with
 * what the browser was shown.
 */
public final class FormDiff {

    private FormDiff() {
    }

    public static Set<String> changed(UiNode rendered, FormBody submitted) {
        UiForm form = formIn(rendered);
        if (form == null) throw new IllegalArgumentException("No form in " + rendered.getClass().getSimpleName());
        Map<String, Object> shown = shown(form);
        Set<String> changed = new LinkedHashSet<>();
        shown.forEach((id, value) -> {
            if (submitted.data().containsKey(id) && !sameValue(value, submitted.data().get(id))) {
                changed.add(id);
            }
        });
        return changed;
    }

    public static Map<String, Object> shown(UiForm form) {
        Map<String, Object> shown = new LinkedHashMap<>();
        for (UiField field : form.getFields()) {
            shown.put(field.getId(), shownValue(field));
        }
        if (form.getContent() != null) form.getContent().forEach(node -> putShown(node, shown));
        return shown;
    }

    private static void putShown(UiNode node, Map<String, Object> shown) {
        switch (node) {
            case UiField field -> shown.put(field.getId(), shownValue(field));
            case UiFieldGroup group -> group.getContent().forEach(child -> putShown(child, shown));
            case UiStack stack -> stack.getChildren().forEach(child -> putShown(child, shown));
            default -> { }
        }
    }

    private static Object shownValue(UiField field) {
        Object value = field.getValue();
        return switch (field.getFieldType()) {
            case SELECT -> {
                List<String> options = field.getOptions().stream().map(UiField.Option::getValue).toList();
                yield value != null && options.contains(String.valueOf(value)) ? String.valueOf(value)
                        : options.isEmpty() ? "" : options.get(0);
            }
            case MULTISELECT -> {
                List<String> options = field.getOptions().stream().map(UiField.Option::getValue).toList();
                yield field.isOrderable()
                        ? field.selectedValues().stream().filter(options::contains).toList()
                        : options.stream().filter(field::isChosen).toList();
            }
            case BOOLEAN -> Boolean.TRUE.equals(value);
            case TEXTAREA, RICHTEXT -> value == null ? "" : value.toString().replace("\r\n", "\n").replace('\r', '\n');
            case NUMBER, CURRENCY, PERCENT -> value == null ? "" : value;
            default -> value == null ? "" : value.toString().replace("\r", "").replace("\n", "");
        };
    }

    private static boolean sameValue(Object shown, Object sent) {
        if (shown instanceof List<?> list) {
            return list.equals(sentList(sent));
        }
        if (shown instanceof Boolean flag) {
            return flag.equals(Boolean.TRUE.equals(sent) || "true".equals(sent));
        }
        String shownText = text(shown);
        String sentText = text(sent);
        if (shownText.equals(sentText)) {
            return true;
        }
        try {
            return new BigDecimal(shownText).compareTo(new BigDecimal(sentText)) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static List<String> sentList(Object sent) {
        if (sent instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return sent == null || sent.toString().isEmpty() ? List.of() : List.of(sent.toString());
    }

    private static String text(Object value) {
        return Objects.toString(value, "");
    }

    static UiForm formIn(UiNode node) {
        if (node instanceof UiForm form) return form;
        if (node instanceof UiPage page) return formIn(page.getNode());
        if (node instanceof UiStack stack) {
            for (UiNode child : stack.getChildren()) {
                UiForm found = formIn(child);
                if (found != null) return found;
            }
        }
        return null;
    }
}
