package global.govstack.smartsearch.element;

import global.govstack.smartsearch.record.JsonRead;
import global.govstack.smartsearch.record.RecordSearchSettings;
import org.joget.apps.app.dao.FormDefinitionDao;
import org.joget.apps.app.model.AppDefinition;
import org.joget.apps.app.model.FormDefinition;
import org.joget.apps.app.service.AppUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Whether the statement an element was given is the statement the application's definition holds
 * for it (8.3.1). The platform hands an element its properties from a definition's JSON, and on some
 * of its paths it has filled every hash variable in that JSON before the element is made (the form
 * drawn for a PDF, a sub-form given as text); a statement filled so holds a person's input and no
 * {@code #} to be refused by. So before the element seals a statement it reads the stored definition
 * itself, as text, with no platform reader between, and seals only a statement that stands there
 * character for character. Where the definition cannot be read, or holds no such element, the
 * statement is refused: nothing is searched that the definition is not seen to hold.
 */
final class DefinitionStatement {

    /** The stored definitions of the application's forms, as text. */
    interface Definitions {
        /** The JSON of the form stored under the id in the application now running; null where none is. */
        String formJson(String formDefId) throws Exception;
    }

    /** The platform's own store: the current application's form definitions. */
    static final Definitions PLATFORM = formDefId -> {
        AppDefinition appDef = AppUtil.getCurrentAppDefinition();
        if (appDef == null) {
            throw new IllegalStateException("no application is current");
        }
        FormDefinitionDao dao = (FormDefinitionDao) AppUtil.getApplicationContext().getBean("formDefinitionDao");
        FormDefinition def = dao.loadById(formDefId, appDef);
        return def == null ? null : def.getJson();
    };

    private DefinitionStatement() {
    }

    /**
     * Why the statement is not the definition's, in words that follow the property's name; null where
     * it is: one of the forms the element stands in ({@code formIds}, the nearest first) is stored, and
     * its text holds an element of this class and id whose {@code recordQuery} is this statement.
     */
    static String notTheDefinitions(Definitions definitions, List<String> formIds, String className,
                                    String elementId, String statement) {
        String given = statement == null ? "" : statement.trim();
        String head = "is not seen to be the statement the application's definition holds for this element: ";
        String tail = "; the search runs only the statement stored in the definition, as it is written there";
        if (elementId == null || elementId.trim().isEmpty()) {
            return head + "the element has no id to be found by" + tail;
        }
        if (formIds.isEmpty()) {
            return head + "the element stands in no form" + tail;
        }
        String differs = null;
        String noElement = null;
        String unread = null;
        String notStored = null;
        for (String formId : formIds) {
            String json;
            try {
                json = definitions.formJson(formId);
            } catch (Exception | LinkageError e) {
                unread = "the definition of form '" + formId + "' could not be read (" + e.getClass().getSimpleName() + ")";
                continue;
            }
            if (json == null) {
                notStored = "no form '" + formId + "' is stored in the application";
                continue;
            }
            List<String> stored = new ArrayList<>();
            try {
                collect(JsonRead.parse(json), className, elementId.trim(), stored, 0);
            } catch (IllegalArgumentException e) {
                unread = "the definition of form '" + formId + "' could not be read (" + e.getMessage() + ")";
                continue;
            }
            if (stored.contains(given)) {
                return null;
            }
            if (stored.isEmpty()) {
                noElement = "the stored form '" + formId + "' holds no element '" + elementId.trim() + "' of this kind";
            } else {
                differs = "the text the element was given differs from the text stored for element '" + elementId.trim()
                        + "' of form '" + formId + "', so something was written into it before the element read it";
            }
        }
        String why = differs != null ? differs : noElement != null ? noElement : unread != null ? unread : notStored;
        return head + why + tail;
    }

    /** The statements of every element of the class and id anywhere in a definition's JSON. */
    private static void collect(Object node, String className, String elementId, List<String> out, int depth) {
        if (depth > 512) {
            throw new IllegalArgumentException("nested too deep");
        }
        if (node instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) node;
            Object props = m.get("properties");
            if (className.equals(m.get("className")) && props instanceof Map
                    && elementId.equals(String.valueOf(((Map<?, ?>) props).get("id")).trim())) {
                Object q = ((Map<?, ?>) props).get(RecordSearchSettings.RECORD_QUERY);
                out.add(q instanceof String ? ((String) q).trim() : "");
            }
            for (Object v : m.values()) {
                collect(v, className, elementId, out, depth + 1);
            }
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) {
                collect(v, className, elementId, out, depth + 1);
            }
        }
    }
}
