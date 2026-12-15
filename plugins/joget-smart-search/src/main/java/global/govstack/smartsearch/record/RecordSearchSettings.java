package global.govstack.smartsearch.record;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * What the smart search element searches when its properties name a record: the record (its table
 * or view), the column searched exactly (a number) and the column searched by a fragment (a name),
 * the columns the result shows, the fields of the form a choice fills and which of them are
 * locked, and the words shown when nothing is found. Every one of them is a property of the
 * element, written by whoever builds the form; none is written into the code, and no domain is
 * named here. An element that names no record ({@link #isRecordMode()} false) is the farmer search
 * as it always was, and these settings are not read.
 *
 * <p>Table and column names reach an SQL statement, so each must be a plain name
 * ({@link #problems()}); what a person types is only ever bound as a parameter.
 *
 * <p>Since 8.3.0 the record may instead be a statement ({@link #RECORD_QUERY}): one {@code SELECT},
 * read as the derived table {@code FROM (<statement>) r} where the record's name stood, so that a
 * view an application realises in its readers, and never makes in the database, can be searched.
 * Where {@code recordQuery} is empty the record is {@code recordTable}, read exactly as before. The
 * statement is a property of the element, as every setting here is: it comes from the application's
 * definition, is sealed by the server with the rest ({@link #toText()}), and is never built from what
 * a person types. It is refused, by name, unless it is one {@code SELECT} that the search can close
 * inside its parentheses ({@link #notOneSelect(String)}).
 *
 * <p>Since 8.3.1 the statement is the definition's text as it is written, and nothing else. The
 * platform writes a request's, a record's or a person's value into an element's property wherever
 * the property holds a hash variable ({@code #requestParam.x#}, {@code #form.t.c#},
 * {@code #currentUser.x#}), unescaped, when the property is first read; a statement read so would be
 * built from a person's input. So a statement that holds a hash variable, or any {@code #} at all,
 * inside its quotes or out, is refused by name here, and the element reads the statement before the
 * platform can fill it and confirms it against the stored definition
 * ({@code SmartSearchElement}). What a statement needs of the person's context can reach it as a
 * bound parameter only, and the search binds one: what was typed.
 */
public final class RecordSearchSettings {

    public static final String RECORD_TABLE = "recordTable";
    /** A {@code SELECT} statement searched in the record's place (8.3.0); empty, the table is. */
    public static final String RECORD_QUERY = "recordQuery";
    /** The name the statement is known by in the search's own statement: {@code FROM (<statement>) r}. */
    public static final String QUERY_ALIAS = "r";
    public static final String EXACT_COLUMN = "exactColumn";
    public static final String FRAGMENT_COLUMN = "fragmentColumn";
    public static final String RESULT_COLUMNS = "resultColumns";
    public static final String POPULATE = "populate";
    public static final String LOCKS = "locks";
    public static final String NOT_FOUND = "notFound";
    public static final String STORE_VALUE = "storeValue";
    public static final String ENTITY_LABEL = "entityLabel";

    /** The most rows a result shows; a search that finds more says so. */
    public static final int MAX_ROWS = 20;
    /** Where, in the words when nothing is found, what was searched for is written. */
    public static final String SEARCHED = "{searched}";
    static final String DEFAULT_NOT_FOUND = "Nothing was found for " + SEARCHED + ".";
    static final String DEFAULT_ENTITY_LABEL = "record";

    private static final Pattern COLUMN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");
    private static final Pattern TABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}(\\.[A-Za-z_][A-Za-z0-9_]{0,63})?");

    /** A column of the result, with the words at its head. */
    public static final class Column {
        public final String column;
        public final String label;

        Column(String column, String label) {
            this.column = column;
            this.label = label;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Column && ((Column) o).column.equals(column) && ((Column) o).label.equals(label);
        }

        @Override
        public int hashCode() {
            return Objects.hash(column, label);
        }
    }

    /** A field of the form a choice fills, and the column of the record it is filled from. */
    public static final class Fill {
        public final String column;
        public final String field;

        Fill(String column, String field) {
            this.column = column;
            this.field = field;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Fill && ((Fill) o).column.equals(column) && ((Fill) o).field.equals(field);
        }

        @Override
        public int hashCode() {
            return Objects.hash(column, field);
        }
    }

    private final String table;
    private final String query;
    private final String exact;
    private final String fragment;
    private final String store;
    private final String notFound;
    private final String entityLabel;
    private final List<Column> columns;
    private final List<Fill> fills;
    private final List<String> locks;
    private final List<String> problems;

    private RecordSearchSettings(String table, String query, String exact, String fragment, String store,
                                 String notFound, String entityLabel, List<Column> columns, List<Fill> fills,
                                 List<String> locks, List<String> problems) {
        this.table = table;
        this.query = query;
        this.exact = exact;
        this.fragment = fragment;
        this.store = store;
        this.notFound = notFound;
        this.entityLabel = entityLabel;
        this.columns = Collections.unmodifiableList(columns);
        this.fills = Collections.unmodifiableList(fills);
        this.locks = Collections.unmodifiableList(locks);
        this.problems = Collections.unmodifiableList(problems);
    }

    /** The settings, read from the element's properties by name. */
    public static RecordSearchSettings from(Function<String, Object> property) {
        String table = text(property.apply(RECORD_TABLE));
        String query = text(property.apply(RECORD_QUERY));
        String exact = text(property.apply(EXACT_COLUMN));
        String fragment = text(property.apply(FRAGMENT_COLUMN));
        String store = text(property.apply(STORE_VALUE));
        String notFound = text(property.apply(NOT_FOUND));
        String entityLabel = text(property.apply(ENTITY_LABEL));
        List<String> problems = new ArrayList<>();
        List<Column> columns = columns(property.apply(RESULT_COLUMNS), problems);
        List<Fill> fills = new ArrayList<>();
        for (String pair : split(text(property.apply(POPULATE)))) {
            int at = pair.indexOf(':');
            String column = at < 0 ? pair : pair.substring(0, at).trim();
            String field = at < 0 ? "" : pair.substring(at + 1).trim();
            fills.add(new Fill(column, field));
        }
        List<String> locks = split(text(property.apply(LOCKS)));

        if (!table.isEmpty() || !query.isEmpty()) {
            if (!table.isEmpty() && !TABLE.matcher(table).matches()) {
                problems.add(RECORD_TABLE + " '" + table + "' is not the plain name of a table or a view");
            }
            String notOne = query.isEmpty() ? null : notOneSelect(query);
            if (notOne != null) {
                problems.add(RECORD_QUERY + " is not one SELECT statement: " + notOne);
            }
            if (exact.isEmpty() && fragment.isEmpty()) {
                problems.add("no column is searched: set " + EXACT_COLUMN + ", " + FRAGMENT_COLUMN + " or both");
            }
            plain(EXACT_COLUMN, exact, problems);
            plain(FRAGMENT_COLUMN, fragment, problems);
            plain(STORE_VALUE, store, problems);
            if (columns.isEmpty()) {
                problems.add(RESULT_COLUMNS + " names no column for the result to show");
            }
            for (Fill f : fills) {
                if (f.field.isEmpty() || !COLUMN.matcher(f.column).matches() || !COLUMN.matcher(f.field).matches()) {
                    problems.add(POPULATE + " entry '" + f.column + ":" + f.field
                            + "' is not <column of the record>:<field of the form>");
                }
            }
            for (String l : locks) {
                plain(LOCKS, l, problems);
            }
        }
        return new RecordSearchSettings(table, query, exact, fragment, store, notFound, entityLabel, columns,
                fills, locks, problems);
    }

    // ---- what the element and the search read --------------------------------------------

    /** Whether the element searches a record its properties name - a table or view, or a statement;
     *  otherwise it is the farmer search. */
    public boolean isRecordMode() {
        return !table.isEmpty() || !query.isEmpty();
    }

    /** Why the settings cannot search, one sentence each; empty when they can. */
    public List<String> problems() {
        return problems;
    }

    public String table() {
        return table;
    }

    /** The statement searched in the record's place, or null where none is set. */
    public String query() {
        return query.isEmpty() ? null : query;
    }

    /** What the search reads FROM: {@code (<statement>) r} where a statement is set, else the table or
     *  view by its name, as before 8.3.0. */
    public String fromClause() {
        return query.isEmpty() ? table : "(" + query + ") " + QUERY_ALIAS;
    }

    /** The record as a log names it: the table, or the words that a statement is searched. */
    public String record() {
        return query.isEmpty() ? table : RECORD_QUERY + (table.isEmpty() ? "" : " (in the place of " + table + ")");
    }

    /** The column searched exactly, or null. */
    public String exactColumn() {
        return exact.isEmpty() ? null : exact;
    }

    /** The column searched by a fragment, or null. */
    public String fragmentColumn() {
        return fragment.isEmpty() ? null : fragment;
    }

    /** The column whose value the element stores: its own setting, else the exact column. */
    public String storeColumn() {
        return !store.isEmpty() ? store : !exact.isEmpty() ? exact : fragment;
    }

    /** The column a chosen row is known by beside its value: the fragment column, else the exact. */
    public String labelColumn() {
        return !fragment.isEmpty() ? fragment : exact;
    }

    public String entityLabel() {
        return entityLabel.isEmpty() ? DEFAULT_ENTITY_LABEL : entityLabel;
    }

    public List<Column> columns() {
        return columns;
    }

    public List<String> columnLabels() {
        List<String> out = new ArrayList<>();
        for (Column c : columns) {
            out.add(c.label);
        }
        return out;
    }

    public List<Fill> fills() {
        return fills;
    }

    /** The fields of the form a choice fills, in order. */
    public List<String> fillFields() {
        List<String> out = new ArrayList<>();
        for (Fill f : fills) {
            if (!out.contains(f.field)) {
                out.add(f.field);
            }
        }
        return out;
    }

    /** The fields of the form that are locked: the person cannot type into them or change them. */
    public List<String> locks() {
        return locks;
    }

    /** The words shown when nothing is found, with what was searched for written in. */
    public String notFoundWords(String searched) {
        return (notFound.isEmpty() ? DEFAULT_NOT_FOUND : notFound).replace(SEARCHED, searched == null ? "" : searched);
    }

    // ---- the settings as the server seals them for the page, and reads them back ------------

    /** The settings as lines of text, in a fixed order, for the server to seal into the page. */
    public String toText() {
        StringBuilder sb = new StringBuilder();
        line(sb, RECORD_TABLE, table);
        if (!query.isEmpty()) {
            // written only where set, so that settings without a statement seal as they did before 8.3.0
            line(sb, RECORD_QUERY, query);
        }
        line(sb, EXACT_COLUMN, exact);
        line(sb, FRAGMENT_COLUMN, fragment);
        line(sb, STORE_VALUE, store);
        line(sb, ENTITY_LABEL, entityLabel);
        line(sb, NOT_FOUND, notFound);
        StringBuilder pop = new StringBuilder();
        for (Fill f : fills) {
            pop.append(pop.length() > 0 ? "," : "").append(f.column).append(':').append(f.field);
        }
        line(sb, POPULATE, pop.toString());
        line(sb, LOCKS, String.join(",", locks));
        for (int i = 0; i < columns.size(); i++) {
            line(sb, RESULT_COLUMNS + "." + i + ".column", columns.get(i).column);
            line(sb, RESULT_COLUMNS + "." + i + ".label", columns.get(i).label);
        }
        return sb.toString();
    }

    /** The settings read back from {@link #toText()}. */
    public static RecordSearchSettings fromText(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String raw : (text == null ? "" : text).split("\n")) {
            int eq = raw.indexOf('=');
            if (eq > 0) {
                m.put(raw.substring(0, eq), unescape(raw.substring(eq + 1)));
            }
        }
        List<Object> cols = new ArrayList<>();
        for (int i = 0; m.containsKey(RESULT_COLUMNS + "." + i + ".column"); i++) {
            Map<String, String> c = new LinkedHashMap<>();
            c.put("column", m.get(RESULT_COLUMNS + "." + i + ".column"));
            c.put("label", m.getOrDefault(RESULT_COLUMNS + "." + i + ".label", ""));
            cols.add(c);
        }
        return from(name -> RESULT_COLUMNS.equals(name) ? cols : m.get(name));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof RecordSearchSettings)) {
            return false;
        }
        RecordSearchSettings s = (RecordSearchSettings) o;
        return table.equals(s.table) && query.equals(s.query) && exact.equals(s.exact)
                && fragment.equals(s.fragment) && store.equals(s.store) && notFound.equals(s.notFound)
                && entityLabel.equals(s.entityLabel) && columns.equals(s.columns) && fills.equals(s.fills)
                && locks.equals(s.locks);
    }

    @Override
    public int hashCode() {
        return Objects.hash(table, query, exact, fragment, store, notFound, entityLabel, columns, fills, locks);
    }

    // ---- the statement searched in the record's place ---------------------------------------

    private static final Pattern BEGINS_WITH_SELECT = Pattern.compile("(?is)select\\b.*");
    /** A hash variable as the platform finds one in a text (AppUtil.processHashVariable, Joget 8.1):
     *  {@code #prefix.key#}. */
    private static final Pattern HASH_VARIABLE = Pattern.compile("#([^#\" ])*\\.([^#\"])*#");
    /** What every refusal of a hash variable ends with. */
    static final String DEFINITIONS_TEXT_ONLY = "the statement is the application definition's text as it is"
            + " written, the platform's hash variables are never read in it, and a person's input reaches a"
            + " search as a bound parameter only";

    /**
     * Why a statement holds what the platform would fill, in words; null where it holds none. The
     * platform fills a hash variable wherever it stands, inside a quoted string as well as outside,
     * so every one is refused wherever it stands, and so is a {@code #} inside a quoted string or
     * name, where one could begin. (A {@code #} outside quotes that begins no hash variable is the
     * comment {@link #notOneSelect(String)} refuses.)
     */
    public static String hashVariable(String sql) {
        String s = sql == null ? "" : sql.trim();
        java.util.regex.Matcher m = HASH_VARIABLE.matcher(s);
        if (m.find()) {
            // named without its hash signs: the words are drawn on the form, where nothing may be filled
            return "it holds the hash variable " + m.group().substring(1, m.group().length() - 1)
                    + " (between two hash signs) at character " + (m.start() + 1) + ": " + DEFINITIONS_TEXT_ONLY;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                int close = closing(s, i, c);
                if (close < 0) {
                    return null;                    // a quote left open: notOneSelect says so
                }
                int at = s.indexOf('#', i);
                if (at >= 0 && at < close) {
                    return "the quoted " + (c == '\'' ? "string" : "name") + " at character " + (i + 1)
                            + " holds a hash sign at character " + (at + 1) + ", where the platform reads a hash variable: "
                            + DEFINITIONS_TEXT_ONLY;
                }
                i = close;
            }
        }
        return null;
    }

    /**
     * Why a statement cannot stand in the record's place, in words; null where it can. It can where
     * it is one {@code SELECT} that the search closes inside {@code FROM (...) r} and nothing else:
     * it begins with the word {@code SELECT} (a {@code WITH} cannot stand inside the derived table on
     * every database); outside its quoted strings and names it holds no {@code ;} (a second
     * statement), no comment ({@code --}, {@code /*}, MySQL's {@code #}), no {@code ?} (a parameter,
     * which would take the place of what is typed), no {@code $} (PostgreSQL's dollar quoting) and
     * no backslash, and its parentheses close where they open, never below the level they start at;
     * every quoted string or name ({@code '...'}, {@code "..."}, {@code `...`}) is closed and holds
     * no backslash, which MySQL reads as an escape and PostgreSQL does not. A statement read so
     * cannot close the search's parenthesis early, comment out the rest of the search, or add a
     * statement after it, on any database the element is used with. The statement is the
     * application's own, read from the element's properties; these refusals keep the search's own
     * statement whole around it, and the platform's database account bounds what it can read.
     *
     * <p>Before any of that (8.3.1), a statement that holds a hash variable, or a {@code #} inside a
     * quoted string or name, is refused ({@link #hashVariable(String)}): no {@code #} stands in a
     * statement the search runs. And one thing these refusals do not read: the functions a
     * {@code SELECT} calls. One {@code SELECT} can call a function with effects (PostgreSQL's
     * {@code setval}, {@code pg_advisory_lock}, {@code dblink_exec} where installed; MySQL's
     * {@code GET_LOCK}, {@code SLEEP}); what the statement may call is bounded by the rights of the
     * database user the platform connects as, which the administrator grants.
     */
    public static String notOneSelect(String sql) {
        String s = sql == null ? "" : sql.trim();
        if (s.isEmpty()) {
            return "it is empty";
        }
        String hash = hashVariable(s);
        if (hash != null) {
            return hash;
        }
        if (!BEGINS_WITH_SELECT.matcher(s).matches()) {
            return "it does not begin with SELECT";
        }
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            char next = i + 1 < s.length() ? s.charAt(i + 1) : '\0';
            if (c == '\'' || c == '"' || c == '`') {
                int close = closing(s, i, c);
                if (close < 0) {
                    return "a quoted " + (c == '\'' ? "string" : "name") + " opened at character " + (i + 1)
                            + " is not closed";
                }
                if (s.substring(i, close + 1).indexOf('\\') >= 0) {
                    return "the quoted " + (c == '\'' ? "string" : "name") + " at character " + (i + 1)
                            + " holds a backslash";
                }
                i = close;
            } else if (c == ';') {
                return "it holds ';' at character " + (i + 1) + ", which would begin another statement";
            } else if ((c == '-' && next == '-') || (c == '/' && next == '*') || c == '#') {
                return "it holds a comment at character " + (i + 1);
            } else if (c == '?') {
                return "it holds '?' at character " + (i + 1) + ", a parameter the search does not bind";
            } else if (c == '$') {
                return "it holds '$' at character " + (i + 1);
            } else if (c == '\\') {
                return "it holds a backslash at character " + (i + 1);
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth < 0) {
                    return "the ')' at character " + (i + 1) + " closes a parenthesis it did not open";
                }
            }
        }
        if (depth != 0) {
            return depth + " '(' " + (depth == 1 ? "is" : "are") + " not closed";
        }
        return null;
    }

    /** Where the quote opened at {@code at} closes, a doubled quote being one of its characters; -1
     *  where it does not close. */
    private static int closing(String s, int at, char quote) {
        for (int j = at + 1; j < s.length(); j++) {
            if (s.charAt(j) == quote) {
                if (j + 1 < s.length() && s.charAt(j + 1) == quote) {
                    j++;
                } else {
                    return j;
                }
            }
        }
        return -1;
    }

    // ---- reading the properties ------------------------------------------------------------

    private static String text(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split(",")) {
            if (!p.trim().isEmpty()) {
                out.add(p.trim());
            }
        }
        return out;
    }

    private static void plain(String property, String name, List<String> problems) {
        if (!name.isEmpty() && !COLUMN.matcher(name).matches()) {
            problems.add(property + " '" + name + "' is not a plain column name");
        }
    }

    /** The result's columns: the platform gives a grid property as rows of column and label; a
     *  plain "column:Label,column:Label" is read as well. */
    private static List<Column> columns(Object v, List<String> problems) {
        List<Object> rows = new ArrayList<>();
        if (v instanceof Object[]) {
            rows.addAll(Arrays.asList((Object[]) v));
        } else if (v instanceof Collection) {
            rows.addAll((Collection<?>) v);
        } else if (v != null) {
            for (String pair : split(String.valueOf(v))) {
                int at = pair.indexOf(':');
                Map<String, String> c = new LinkedHashMap<>();
                c.put("column", at < 0 ? pair : pair.substring(0, at).trim());
                c.put("label", at < 0 ? "" : pair.substring(at + 1).trim());
                rows.add(c);
            }
        }
        List<Column> out = new ArrayList<>();
        for (Object r : rows) {
            if (!(r instanceof Map)) {
                continue;
            }
            String column = text(((Map<?, ?>) r).get("column"));
            String label = text(((Map<?, ?>) r).get("label"));
            if (column.isEmpty()) {
                continue;
            }
            if (!COLUMN.matcher(column).matches()) {
                problems.add(RESULT_COLUMNS + " column '" + column + "' is not a plain column name");
                continue;
            }
            out.add(new Column(column, label.isEmpty() ? column : label));
        }
        return out;
    }

    private static void line(StringBuilder sb, String key, String value) {
        sb.append(key).append('=').append(value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r"))
          .append('\n');
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
