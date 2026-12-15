package global.govstack.smartsearch.element;

import org.joget.apps.app.service.AppUtil;
import org.joget.apps.form.model.Element;
import org.joget.apps.form.model.Form;
import org.joget.apps.form.model.FormBuilderPaletteElement;
import org.joget.apps.form.model.FormData;
import org.joget.apps.form.service.FormUtil;
import org.joget.commons.util.LogUtil;
import org.joget.plugin.base.HashVariableSupportedMap;
import global.govstack.smartsearch.record.Json;
import global.govstack.smartsearch.record.RecordSearchSettings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Smart Farmer Search Form Element
 *
 * A Joget form element that provides intelligent farmer lookup with:
 * - Single text box with pattern auto-detection (ID/Phone → instant result)
 * - Progressive criteria builder with confidence indicator
 * - Statistical estimation (no real-time DB counts)
 * - Fuzzy matching (Levenshtein + Soundex)
 * - Recent farmers quick-access (localStorage)
 *
 * Phase 3: Basic UI Implementation
 *
 * The search of a record the properties name (8.2.0): where the property recordTable names a table
 * or a view, the element searches that record instead — exactly by exactColumn, or by a fragment of
 * fragmentColumn — shows resultColumns, fills the form's fields populate names from the record
 * chosen and locks the fields locks names, and says notFound when nothing is found. Everything is
 * read from the element's properties (RecordSearchSettings); the page asks RecordSearchWebService.
 * An element that names no record is the farmer search, unchanged.
 *
 * The statement searched in a record's place, recordQuery (8.3.0), is the application definition's
 * text and never a text the platform filled (8.3.1). The platform fills the hash variables of an
 * element's property, unescaped, when the property is first read (ExtDefaultPlugin.setProperties
 * wraps the properties in a HashVariableSupportedMap), so the element (1) keeps the statement as it
 * is handed, before that map exists, and reads it from there and never through the map
 * (setProperties, setProperty, recordProperty); (2) refuses, through RecordSearchSettings, a
 * statement that holds a hash variable or a '#', inside quotes or out; and (3) before it seals a
 * statement it was handed with its properties, confirms that the stored definition of the form it
 * stands in holds that statement character for character (DefinitionStatement), which also refuses
 * a statement the platform filled before the element was made and one a page supplied.
 */
public class SmartSearchElement extends Element implements FormBuilderPaletteElement {

    private static final String CLASS_NAME = SmartSearchElement.class.getName();
    private static final String VERSION = "8.1-SNAPSHOT-phase3";

    /** Where the stored definitions are read from, and what seals the settings: the platform's; the
     *  element's own tests stand in for them. */
    static DefinitionStatement.Definitions definitions = DefinitionStatement.PLATFORM;
    static Function<String, String[]> sealer = RecordSearchWebService::seal;

    /** Whether the platform handed the element its properties (setProperties): it was made from a
     *  definition, and its statement is confirmed against the stored one before it is sealed. */
    private boolean handed;
    /** Whether statementAsHanded is the statement as it was handed or set, read before the
     *  platform's map could fill it. */
    private boolean statementHeld;
    private Object statementAsHanded;

    /**
     * The properties as the platform hands them, from the definition it parsed. The statement is
     * taken here, before ExtDefaultPlugin wraps the properties in the map that fills hash variables
     * on a property's first reading. Properties handed already wrapped may be filled already and
     * reading one would fill it: their statement is not taken, and is confirmed against the stored
     * definition like every statement handed.
     */
    @Override
    public void setProperties(Map<String, Object> properties) {
        handed = true;
        if (properties instanceof HashVariableSupportedMap) {
            statementHeld = false;
            statementAsHanded = null;
        } else {
            statementHeld = true;
            statementAsHanded = properties == null ? null : properties.get(RecordSearchSettings.RECORD_QUERY);
        }
        super.setProperties(properties);
    }

    /** A property set on the element by the server's own code; a statement set so is kept as set. */
    @Override
    public void setProperty(String property, Object value) {
        if (RecordSearchSettings.RECORD_QUERY.equals(property)) {
            statementHeld = true;
            statementAsHanded = value;
        }
        super.setProperty(property, value);
    }

    /** A setting of the record search: the statement as it was handed, never as the platform's map
     *  would fill it; every other setting as before. */
    Object recordProperty(String name) {
        if (RecordSearchSettings.RECORD_QUERY.equals(name) && statementHeld) {
            return statementAsHanded;
        }
        return getProperty(name);
    }

    /** The ids of the forms the element stands in, the nearest first. */
    private List<String> formsStoodIn() {
        List<String> ids = new ArrayList<>();
        Element p = getParent();
        for (int i = 0; p != null && i < 64; i++, p = p.getParent()) {
            if (p instanceof Form) {
                String id = p.getPropertyString("id");
                if (id != null && !id.trim().isEmpty() && !ids.contains(id.trim())) {
                    ids.add(id.trim());
                }
            }
        }
        return ids;
    }

    @Override
    public String getName() {
        return "Smart Farmer Search";
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public String getDescription() {
        return "Progressive farmer search with confidence estimation and fuzzy matching";
    }

    @Override
    public String getLabel() {
        return "Smart Farmer Search";
    }

    @Override
    public String getClassName() {
        return CLASS_NAME;
    }

    @Override
    public String getFormBuilderCategory() {
        return "GovStack";
    }

    @Override
    public int getFormBuilderPosition() {
        return 110;
    }

    @Override
    public String getFormBuilderIcon() {
        return "<i class=\"fa fa-search\"></i>";
    }

    @Override
    public String getFormBuilderTemplate() {
        return "<div class='form-cell'><label class='label'>Smart Farmer Search</label>" +
               "<div class='form-cell-value'>" +
               "<div style='padding:10px;border:1px dashed #ccc;border-radius:4px;background:#f9f9f9;'>" +
               "<i class='fa fa-search'></i> Farmer Search (configure in properties)" +
               "</div></div></div>";
    }

    @Override
    public String getPropertyOptions() {
        return AppUtil.readPluginResource(
            getClass().getName(),
            "/properties/SmartSearchElement.json",
            null,
            true,
            null
        );
    }

    @Override
    public String renderTemplate(FormData formData, Map dataModel) {
        // An element whose properties name a record searches that record; one that names none is
        // the farmer search below, unchanged.
        RecordSearchSettings record = RecordSearchSettings.from(this::recordProperty);
        if (record.isRecordMode()) {
            return renderRecordSearch(formData, dataModel, record);
        }

        String template = "SmartSearchElement.ftl";

        // Get properties with defaults
        String fieldId = getPropertyString("id");
        if (fieldId == null || fieldId.isEmpty()) {
            fieldId = "farmerId";
        }

        // Which value to store (nationalId, id, or phone)
        String storeValue = getPropertyString("storeValue");
        if (storeValue == null || storeValue.isEmpty()) {
            storeValue = "nationalId"; // Default to nationalId for interoperability
        }

        String label = getPropertyString("label");
        if (label == null || label.isEmpty()) {
            label = "Select Farmer";
        }

        String displayMode = getPropertyString("displayMode");
        if (displayMode == null || displayMode.isEmpty()) {
            displayMode = "popup";
        }

        // API configuration
        String apiEndpoint = getPropertyString("apiEndpoint");
        if (apiEndpoint == null || apiEndpoint.isEmpty()) {
            apiEndpoint = "/jw/api/fss";
        }

        String apiId = getPropertyString("apiId");
        if (apiId == null) {
            apiId = "";
        }

        String apiKey = getPropertyString("apiKey");
        if (apiKey == null) {
            apiKey = "";
        }

        // Display columns configuration
        String displayColumns = getPropertyString("displayColumns");
        if (displayColumns == null || displayColumns.isEmpty()) {
            displayColumns = "nationalId,firstName,lastName,district,village";
        }

        // Input detection patterns
        String nationalIdPattern = getPropertyString("nationalIdPattern");
        if (nationalIdPattern == null || nationalIdPattern.isEmpty()) {
            nationalIdPattern = "^\\d{9,13}$";
        }

        String nationalIdMinLengthStr = getPropertyString("nationalIdMinLength");
        int nationalIdMinLength = 4;
        try {
            nationalIdMinLength = Integer.parseInt(nationalIdMinLengthStr);
        } catch (Exception e) {
            // Use default
        }

        String phonePattern = getPropertyString("phonePattern");
        if (phonePattern == null || phonePattern.isEmpty()) {
            phonePattern = "^\\+?\\d{8,}$";
        }

        String phoneMinLengthStr = getPropertyString("phoneMinLength");
        int phoneMinLength = 8;
        try {
            phoneMinLength = Integer.parseInt(phoneMinLengthStr);
        } catch (Exception e) {
            // Use default
        }

        // Auto-select configuration
        // Default to true if property hasn't been configured yet (null)
        // If explicitly unchecked (empty string after save), use false
        String autoSelectSingleResultStr = getPropertyString("autoSelectSingleResult");
        boolean autoSelectSingleResult;
        if (autoSelectSingleResultStr == null) {
            autoSelectSingleResult = true; // Default for new/unconfigured elements
        } else {
            autoSelectSingleResult = "true".equalsIgnoreCase(autoSelectSingleResultStr);
        }

        String autoSelectMinScoreStr = getPropertyString("autoSelectMinScore");
        int autoSelectMinScore = 90;
        try {
            autoSelectMinScore = Integer.parseInt(autoSelectMinScoreStr);
        } catch (Exception e) {
            // Use default
        }

        // Same logic for notification - default to true if not configured
        String showAutoSelectNotificationStr = getPropertyString("showAutoSelectNotification");
        boolean showAutoSelectNotification;
        if (showAutoSelectNotificationStr == null) {
            showAutoSelectNotification = true;
        } else {
            showAutoSelectNotification = "true".equalsIgnoreCase(showAutoSelectNotificationStr);
        }

        // Recent farmers config (Issue #1, #2)
        // Default to true to maintain backward compatibility (panel was always shown before)
        String showRecentFarmersStr = getPropertyString("showRecentFarmers");
        boolean showRecentFarmers;
        if (showRecentFarmersStr == null) {
            showRecentFarmers = true; // Default for new/unconfigured elements (backward compat)
        } else {
            showRecentFarmers = "true".equalsIgnoreCase(showRecentFarmersStr);
        }

        String maxRecentFarmersStr = getPropertyString("maxRecentFarmers");
        int maxRecentFarmers = 5; // Match JSON default
        try {
            if (maxRecentFarmersStr != null && !maxRecentFarmersStr.isEmpty()) {
                maxRecentFarmers = Integer.parseInt(maxRecentFarmersStr);
                // Clamp to reasonable range
                if (maxRecentFarmers < 1) maxRecentFarmers = 1;
                if (maxRecentFarmers > 20) maxRecentFarmers = 20;
            }
        } catch (NumberFormatException e) {
            // Use default
        }

        // Get current value (farmer ID)
        String value = FormUtil.getElementPropertyValue(this, formData);
        if (value == null) {
            value = "";
        }

        // Base URL for static resources (PluginWebSupport)
        String resourceBase = "/jw/web/json/plugin/" + SmartSearchResources.class.getName() + "/service?file=";

        // Generate unique element ID to avoid collisions
        // Use fieldId + timestamp for uniqueness
        String elementId = "fss_" + fieldId + "_" + System.currentTimeMillis();

        // Add to data model - these become FreeMarker variables
        dataModel.put("fieldId", fieldId);
        dataModel.put("storeValue", storeValue);
        dataModel.put("value", value);
        dataModel.put("displayMode", displayMode);
        dataModel.put("resourceBase", resourceBase);
        dataModel.put("apiEndpoint", apiEndpoint);
        dataModel.put("apiId", apiId);
        dataModel.put("apiKey", apiKey);
        String entityLabel = getPropertyString("entityLabel");
        dataModel.put("entityLabel", (entityLabel == null || entityLabel.trim().isEmpty()) ? "farmer" : entityLabel.trim());
        String simpleSearch = getPropertyString("simpleSearch");
        dataModel.put("simpleSearch", (simpleSearch == null || simpleSearch.trim().isEmpty()) ? "false" : simpleSearch.trim());
        String populate = getPropertyString("populate");
        dataModel.put("populate", (populate == null) ? "" : populate.trim());
        dataModel.put("elementId", elementId);
        dataModel.put("displayColumns", displayColumns);

        // Input detection patterns
        dataModel.put("nationalIdPattern", nationalIdPattern);
        dataModel.put("nationalIdMinLength", nationalIdMinLength);
        dataModel.put("phonePattern", phonePattern);
        dataModel.put("phoneMinLength", phoneMinLength);

        // Auto-select configuration
        dataModel.put("autoSelectSingleResult", autoSelectSingleResult);
        dataModel.put("autoSelectMinScore", autoSelectMinScore);
        dataModel.put("showAutoSelectNotification", showAutoSelectNotification);

        // Recent farmers configuration (Issue #1, #2)
        dataModel.put("showRecentFarmers", showRecentFarmers);
        dataModel.put("maxRecentFarmers", maxRecentFarmers);

        LogUtil.debug(CLASS_NAME, "Rendering SmartSearchElement: fieldId=" + fieldId + 
                      ", displayMode=" + displayMode + ", apiEndpoint=" + apiEndpoint);

        // Render template
        String html = FormUtil.generateElementHtml(this, formData, template, dataModel);
        return html;
    }

    /**
     * The search of the record the element's properties name (RecordSearchSettings): its field, its
     * result's columns, the fields a choice fills and locks, and the settings sealed for the page to
     * send back to RecordSearchWebService. Settings that cannot search are named on the form.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private String renderRecordSearch(FormData formData, Map dataModel, RecordSearchSettings record) {
        String fieldId = getPropertyString("id");
        String value = FormUtil.getElementPropertyValue(this, formData);
        if (value == null) {
            value = "";
        }
        String elementId = "rss_" + fieldId + "_" + System.currentTimeMillis();
        String serviceUrl = "/jw/web/json/plugin/" + RecordSearchWebService.class.getName() + "/service";
        String resourceBase = "/jw/web/json/plugin/" + SmartSearchResources.class.getName() + "/service?file=";
        List<String> problems = new ArrayList<>(record.problems());
        if (handed && record.query() != null) {
            // made from a definition: only the statement the stored definition holds is sealed
            String why = DefinitionStatement.notTheDefinitions(definitions, formsStoodIn(), getClassName(),
                    fieldId, record.query());
            if (why != null) {
                problems.add(RecordSearchSettings.RECORD_QUERY + " " + why);
            }
        }

        dataModel.put("recordMode", Boolean.TRUE);
        dataModel.put("fieldId", fieldId);
        dataModel.put("value", value);
        dataModel.put("elementId", elementId);
        dataModel.put("resourceBase", resourceBase);
        dataModel.put("serviceUrl", serviceUrl);
        dataModel.put("entityLabel", record.entityLabel());
        dataModel.put("columns", record.columnLabels());
        dataModel.put("fills", record.fillFields());
        dataModel.put("locks", record.locks());
        dataModel.put("problems", problems);

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("elementId", elementId);
        config.put("serviceUrl", serviceUrl);
        config.put("entityLabel", record.entityLabel());
        config.put("columns", record.columnLabels());
        config.put("fills", record.fillFields());
        config.put("locks", record.locks());
        config.put("problems", problems);
        dataModel.put("config", Json.of(config));

        if (problems.isEmpty()) {
            String[] sealed = sealer.apply(record.toText());
            dataModel.put("token", sealed[0]);
            dataModel.put("nonce", sealed[1]);
        } else {
            LogUtil.warn(CLASS_NAME, "The record search " + fieldId + " cannot search: " + problems);
        }
        return FormUtil.generateElementHtml(this, formData, "RecordSearchElement.ftl", dataModel);
    }

    @Override
    public FormData formatDataForValidation(FormData formData) {
        // No special validation formatting needed
        return formData;
    }

    @Override
    public Boolean selfValidate(FormData formData) {
        // Validate that a farmer is selected if field is required
        String required = getPropertyString("required");
        if ("true".equalsIgnoreCase(required)) {
            String value = FormUtil.getElementPropertyValue(this, formData);
            if (value == null || value.trim().isEmpty()) {
                RecordSearchSettings record = RecordSearchSettings.from(this::recordProperty);
                formData.addFormError(getPropertyString("id"), record.isRecordMode()
                        ? "Choose the " + record.entityLabel() + "."
                        : "Please select a farmer");
                return false;
            }
        }
        return true;
    }
}
