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
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

/**
 * Which fields of an edit form the user changed: what the browser sent, compared with what it was
 * shown for the stored entry. A form cannot hold every value an entry can have — a line break in a
 * one-line field, "not set" in a select without such an option, a name that is no longer among the
 * options, the order of a sorted list — so writing back every field writes back what the form lost;
 * applying only the changed ones keeps the rest exactly as stored.
 *
 * <p>{@link #shown} is the browser's side of it in one place: the value each control holds for the
 * field as rendered, in the terms the client sends.
 */
public final class FormDiff {

    private FormDiff() {
    }

    /**
     * The fields of {@code rendered} — the form, or the stack or page that holds it — whose sent value differs from
     * the shown one; a field the body does not carry is not changed.
     */
    public static Set<String> changed(UiNode rendered, FormBody submitted) {
        UiForm form = formIn(rendered);
        if (form == null) throw new IllegalArgumentException("No form in " + rendered.getClass().getSimpleName());
        Map<String, Object> shown = shown(form);
        Set<String> changed = new LinkedHashSet<>();
        shown.forEach((id, value) -> {
            if (submitted.data().containsKey(id) && !same(value, submitted.data().get(id))) {
                changed.add(id);
            }
        });
        return changed;
    }

    /**
     * What a browser holds for each field of {@code form}: a select its value when that is an option,
     * else its first option; a one-line text field its text without line breaks; a text area its text with
     * line feeds only; a list of checkboxes the ticked options in the order they stand; nothing as empty.
     */
    public static Map<String, Object> shown(UiForm form) {
        Map<String, Object> shown = new LinkedHashMap<>();
        for (UiField field : form.getFields()) {
            shown.put(field.getId(), shownValue(field));
        }
        return shown;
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

    /** Whether a shown and a sent value are the same; the client sends an empty field as {@code null}. */
    private static boolean same(Object shown, Object sent) {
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

    /** The first form in {@code node}, itself or inside its page or stacks; null for none. */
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
