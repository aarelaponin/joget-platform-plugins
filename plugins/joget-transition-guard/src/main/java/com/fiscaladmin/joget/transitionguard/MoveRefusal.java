package com.fiscaladmin.joget.transitionguard;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.joget.apps.app.service.AppUtil;
import org.joget.apps.form.dao.FormDataDao;
import org.joget.apps.form.model.Element;
import org.joget.apps.form.model.Form;
import org.joget.apps.form.model.FormData;
import org.joget.apps.form.model.FormRow;
import org.joget.apps.form.model.FormRowSet;
import org.joget.apps.form.model.FormValidator;
import org.joget.apps.form.service.FormUtil;
import org.joget.commons.util.LogUtil;
import org.joget.workflow.util.WorkflowUtil;

/**
 * A refusal's own words on the page (1.6.0; METHOD-2026-10-16-01, construct 1; MT-DM's request of
 * 15 October 2026, item 1).
 *
 * <p>{@link TransitionGuard} refuses a move after its act is saved, as the form's post-processor,
 * and the platform then shows "Form Submitted": a post-processor is given the saved row's id and no
 * form data to write an error on (FormUtil.executePostFormSubmissionProccessor, wflow-core). This
 * validator stands on the move's hidden field of a trigger form, which the platform runs before it
 * stores the act (FormUtil.executeValidators: an element's own validator, skipped only for a
 * read-only element). Given the guard's own properties, the state the move leaves from
 * ({@code fromState}) and the words the model gives each condition ({@code refusals}, one line
 * {@code <condition>|<words>}, the condition a term of the move's guard exactly as written, or
 * {@code withheld_from}), it judges the move as the guard would:
 * <ul>
 *   <li>the record the act names, read through {@code targetForm}; none, or one not in
 *       {@code fromState}, is left to the root guard, which refuses it in its own words;</li>
 *   <li>the person the move is withheld from ({@code withheld}), then each term of the guard in
 *       order; the first that fails decides. Where the model gives it words, they are said at the
 *       head of the form (the form's own error, form.ftl {@code form-error-message}), with
 *       {@code {attribute}} filled from the record, or, for a term {@code none(...)}, from the
 *       first row of the other record that breaks it; the act is not saved; and the history
 *       entries and alerts the model marks for a refusal ({@code refused}) are written, since the
 *       post-processor will not run.</li>
 *   <li>Where the model gives the failed term no words (1.7.0; METHOD-2026-11-03-13, MT-DM's
 *       hand-off of 22 October 2026, item 1), the move is refused all the same, before the save.
 *       From 1.7.0 to 1.16.0 it was said in words drawn from the guard: the move's name
 *       ({@code moveName}, else its identifier made into words) and the failed term, filled from the
 *       record ({@link #guardWords}); from 1.16.1 it is said as the page says it (R181, below). No
 *       refused move ends on "Form Submitted". Until 1.7.0 the save went on and the guard refused it
 *       after the save, behind the platform's "Form Submitted".</li>
 *   <li>The move's requirement (1.12.0; METHOD-2026-11-05-97, R55, G-e; UC-DM-10, 1b): where the kit gives the line
 *       {@code requires} - the move's rule of the root guard's {@code exists}, for a move that carries both a
 *       {@code requires} and a history entry written on its refusal - it is judged after the person the move is
 *       withheld from and before the guard's terms, as joget-require-guard's RequireGuard judges the same line
 *       ({@link #requiresFails}). Where it fails, the rows marked for a refusal are written with who asked and the act
 *       is not saved; its words are said once, since the root guard, which the platform runs before this validator,
 *       says them already ({@link #saidAlready}).</li>
 *   <li>A term {@code some(...)} (1.12.0) is judged as the guard judges it; it fails where no row is found, so its
 *       words are filled from the record moved.</li>
 *   <li>A condition's comparison of two attributes (1.13.0; METHOD-2026-11-05-133, R75) is judged as the guard judges
 *       it ({@link TransitionGuard#meets}); the row that breaks a term {@code none(...)} is the first row found that
 *       meets it, and the guard's own words say the comparison in words ({@link #conditionWords}).</li>
 *   <li>A comparison with a number (1.14.0; METHOD-2026-11-05-145, R80) is judged as the guard judges it, as numbers
 *       and never as words ({@link TransitionGuard#amount}), in a term over the record moved and in the condition of a
 *       term over another record's rows alike; the guard's own words say it in words ("outstanding amount is more than
 *       0").</li>
 *   <li>The option's words, and a stated order (1.15.0; METHOD-2026-11-05-185, R99; MT-DM's request 28 of 8 December
 *       2026, item 1). Where the kit gives {@code words} - one line for each attribute a refusal's words name that
 *       holds a code of a list or a state of a lifecycle - {@code {attribute}} is filled with the code's words and no
 *       longer with the code: {@code <record>|<attribute>|=|<code>=<words>&...} gives words fixed when the application
 *       is generated (a lifecycle's states, a fixed list), each code and each of its words percent-encoded;
 *       {@code <record>|<attribute>|@|<form>|<table>|<codeColumn>|<wordsColumn>} names a list the administration
 *       maintains, whose words are read from its table while the move is judged, so that a value relabelled there is
 *       said as it now stands. {@code <record>} is {@code this} for the record moved, or the other record as a term
 *       {@code none(...)} names it. A value its list does not hold, or a list that cannot be read, is said as stored
 *       ({@link #worded}). Where the kit gives {@code firstBy} - one line {@code <term>|<attribute>} for a term
 *       {@code none(...)} - the row the words are filled from is the first by that attribute, ascending, as the
 *       database orders it (FormDataDao.find's {@code sort}, which wflow-core 9.0.7 writes as
 *       {@code ORDER BY e.customProperties.<attribute>}); among rows that hold the same value of it the order is the
 *       platform's, as before. A configuration with neither key is judged and filled exactly as 1.14.0 did.</li>
 *   <li>A refusal never loses its subject (R172; METHOD-2026-11-05-331). Where the model's words name a
 *       {@code {attribute}} that the row they are filled from leaves empty - the attribute absent, empty, or blank -
 *       the words are not said with a hole where the name stood: the refusal says
 *       the move's name with "not available" ({@link #notAvailable}), as the kit's page says the act's own label
 *       with "not available" over a fact of the record (joget-spec-kit, tools/acts.py, {@code termOwn}, R158). It
 *       holds for a failed term's words and for the words of a move withheld from its requester alike. Words whose
 *       every name is filled, and words that name none, are said exactly as before.</li>
 *   <li>The server and the page say the same refusal (1.16.1; R181, METHOD-2026-11-05-349). A failed term the model
 *       gives no words is said as the kit's page says it under a held term without words, the move's name with "not
 *       available" ({@link #notAvailable}); the condition in the guard's words ({@link #guardWords}), said until
 *       1.16.0, now goes to the server's log beside it. A name is empty where its value is made only of what the
 *       page's {@code String.prototype.trim} removes - the no-break space and the ideographic space among them - and
 *       filled where it holds anything else, by the one rule {@link TransitionGuard#blank}. The words are filled by
 *       the guard's one filling of a text's names, {@link TransitionGuard#fillNames}, which fills a template's
 *       content too; the two fillers {@code fill} of 1.6.0 and 1.15.0, left without a caller by R172, are gone.</li>
 *   <li>A line judged against the record it refers to (1.17.0; R249, R230's decision on MT-DM's request 18). A term
 *       {@code none(...)} whose condition compares an attribute of the row with an attribute of the record a reference
 *       of the row names ({@link TransitionGuard#PAIR_REF}) is judged as the guard judges it, the record read through
 *       {@code references} and {@code records} ({@link TransitionGuard.Referred}). Its words may name
 *       {@code {<ref>.<attribute>}}, filled from the record the breaking row's reference names, and said by its words
 *       where a line of {@code words} names {@code <record>|<ref>.<attribute>}; where that record cannot be read or
 *       leaves the attribute empty, the move's name with "not available", as for every name. The breaking row is the
 *       first the database returns in the order {@code firstBy} states, as 1.15.0 asks it: a column of the platform's
 *       tables is kept as text, so the first by an amount is the first in text order - "1850.00" before "310.00" -
 *       and a page that shows the line the server names reads its lines in that order too.</li>
 * </ul>
 * Fail-open, as the other validators of this library are: a validator that cannot judge passes,
 * and the guard behind it still refuses. Its config is generated by the kit's projectors from the
 * model; never hand-authored.
 */
public class MoveRefusal extends FormValidator {

    private static final String CN = MoveRefusal.class.getName();
    static final String WITHHELD = "withheld_from";

    /** The guard whose rows a refusal writes (1.9.0: so that its clock and its user can be passed in). */
    private final TransitionGuard guard;

    public MoveRefusal() {
        this(new TransitionGuard());
    }

    MoveRefusal(TransitionGuard guard) {
        this.guard = guard;
    }

    @Override public String getName() { return "Move Refusal"; }
    @Override public String getVersion() { return "1.17.0"; }
    @Override public String getDescription() {
        return "Judges a move before its act is saved and says a refusal in the model's own words.";
    }
    @Override public String getLabel() { return "Move Refusal"; }
    @Override public String getClassName() { return getClass().getName(); }
    @Override public String getPropertyOptions() { return "[]"; }
    @Override public String getElementDecoration() { return ""; }

    @Override
    public boolean validate(Element element, FormData data, String[] values) {
        try {
            FormDataDao dao = (FormDataDao) AppUtil.getApplicationContext().getBean("formDataDao");
            if (dao == null) return true;
            Form root = FormUtil.findRootForm(element);
            String keyField = str(getProperties(), "targetField");
            String key = value(keyField, root, data);
            String reasonField = str(getProperties(), "reasonField");
            String reason = reasonField.isEmpty() ? "" : value(reasonField, root, data);
            Judged j = judge(getProperties(), dao, guard.actor(), key, reason);
            if (j == null) return true;
            String at = FormUtil.getElementParameterName(root != null ? root : element);
            // 1.12.0: a requirement's words are the root guard's too, said before this validator runs
            // (FormUtil.executeValidators: the root's validator, then each element's); said once
            if (!(j.byRequires && saidAlready(data.getFormError(at), j.words))) data.addFormError(at, j.words);
            return false;
        } catch (Exception e) {                       // noqa: fail open; the guard still refuses
            LogUtil.error(CN, e, "move-refusal: could not judge the move - left to the guard");
            return true;
        }
    }

    /** A field's value on this save: the request's, else the element's. */
    private static String value(String fieldId, Form root, FormData data) {
        if (fieldId.isEmpty()) return "";
        String v = data.getRequestParameter(fieldId);
        if ((v == null || v.trim().isEmpty()) && root != null) {
            Element el = FormUtil.findElement(fieldId, root, data);
            if (el != null) v = FormUtil.getElementPropertyValue(el, data);
        }
        return v == null ? "" : v.trim();
    }

    /**
     * The validator's whole work, with its collaborators passed in (the test seam): the words of
     * the refusal, filled, after the rows marked for a refusal are written; or null where the move
     * is not refused here.
     */
    String refuse(Map properties, FormDataDao dao, String actor, String key, String reason) {
        Judged j = judge(properties, dao, actor, key, reason);
        return j == null ? null : j.words;
    }

    /** What the validator decided (1.12.0): the words of the refusal, and whether the move's requirement made it. */
    static final class Judged {
        final String words;
        final boolean byRequires;

        Judged(String words, boolean byRequires) {
            this.words = words;
            this.byRequires = byRequires;
        }
    }

    /** {@link #refuse}, with what refused the move (1.12.0); null where the move is not refused here. */
    Judged judge(Map properties, FormDataDao dao, String actor, String key, String reason) {
        String entity = str(properties, "entity");
        String tableName = str(properties, "tableName");
        String statusField = str(properties, "statusField").isEmpty() ? "status" : str(properties, "statusField");
        String targetForm = str(properties, "targetForm").isEmpty() ? entity : str(properties, "targetForm");
        String transitions = str(properties, "transitions");
        if (entity.isEmpty() || tableName.isEmpty() || transitions.isEmpty()) return null;
        String action = transitions.split("\\|")[0].split(">", -1)[0].trim();
        String[] hit = TransitionGuard.findTransition(transitions, action);
        if (hit == null) return null;
        FormRow record = TransitionGuard.findTarget(dao, targetForm, tableName,
                str(properties, "targetKeyColumn"), key);
        if (record == null) return null;                      // the root guard's to refuse
        String current = nz(record.getProperty(statusField));
        String from = str(properties, "fromState");
        if (!from.isEmpty() && !from.equals(current)) return null;   // the root guard's too
        Map<String, String> words = refusals(str(properties, "refusals"));
        Map<String, String[]> wording = wording(str(properties, "words"));      // 1.15.0: a code said by its words
        Map<String, String> firstBy = refusals(str(properties, "firstBy"));     // 1.15.0: <term>|<attribute>
        String said = null;
        String why = null;
        String guardSays = "";                        // R181: the condition in words, for the log alone
        boolean byRequires = false;
        RowStamp stamp = guard.stampNow();            // 1.12.0: the one reading of the clock, its day read by `before today`
        String today = stamp.at.toLocalDate().toString();
        String held = TransitionGuard.withheldAttr(str(properties, "withheld"), action);
        String requester = held.isEmpty() ? "" : nz(record.getProperty(held)).trim();
        if (!requester.isEmpty() && requester.equalsIgnoreCase(actor)) {
            String w = words.get(WITHHELD);
            // 1.7.0: words of the guard's own where the model gives none, never "Form Submitted"
            // R172: a name the record leaves empty never leaves a hole in the sentence
            said = w != null ? wholeOrNotAvailable(w, record, THIS, wording, dao, properties, action)
                    : moveName(properties, action) + " is refused: you are the record's "
                      + words(held) + ", and another person makes this move.";
            why = "'" + actor + "' is the record's " + held + " and may not make this move";
        } else if ((why = requiresFails(str(properties, "requires"), action, record, dao)) != null) {
            // 1.12.0 (METHOD-2026-11-05-97, R55, G-e): the move's requirement, judged as the root guard judges it
            said = why;
            byRequires = true;
        } else if (!hit[2].isEmpty()) {
            for (String term : TransitionGuard.andTerms(hit[2])) {
                boolean other = TransitionGuard.isOther(term);
                boolean some = other && term.trim().startsWith("some(");
                String fail = other ? guard.evalOther(term, record, record.getId(), properties, dao, today)
                                    : guard.evalTerm(term, record);
                if (fail == null) continue;
                // the term the form's root guard already asks, in the model's words: its refusal
                if (term.equals(str(properties, "rootAsks"))) return null;
                String w = words.get(term);
                // 1.12.0: a term some(...) that fails has no row to fill its words from; they come from the record
                // 1.15.0: the row is read in the order the kit states for the term (firstBy), where it states one
                FormRow source = other && !some
                        ? breaker(term, record, properties, dao, today, firstBy.get(term)) : record;
                // 1.7.0: a term the model gives no words is refused before the save, never left to the
                // post-processor behind "Form Submitted"
                // 1.15.0: a code is said by its words, of the record the words are filled from
                // R172: where a name of the words is empty on that row, the move's name with "not available"
                // R181: a term the model gives no words is said as the kit's page says it, the move's name with
                // "not available"; the condition in the guard's words goes to the log alone
                said = w != null ? wholeOrNotAvailable(w, source == null ? new FormRow() : source,
                                        other && !some ? otherRecord(term) : THIS, wording, dao, properties, action)
                        : notAvailable(properties, action);
                if (w == null) guardSays = " (" + guardWords(moveName(properties, action), term, fail, record) + ")";
                why = fail;
                break;
            }
        }
        if (said == null) return null;
        TransitionGuard.Move m = new TransitionGuard.Move("REJECTED: " + why, false, true,
                current, current, reason == null ? "" : reason, stamp, said);
        String notWritten = guard.writeRefusedRows(properties, dao, entity, record, record.getId(),
                action, actor, m);
        LogUtil.info(CN, entity + " " + key + " action=" + action + " by " + actor
                + " refused before the save: " + said + guardSays + notWritten);
        return new Judged(said, byRequires);
    }

    /** The move's name as a person reads it: {@code moveName}, else its identifier made into words. */
    static String moveName(Map properties, String action) {
        String named = str(properties, "moveName");
        if (!named.isEmpty()) return named;
        String w = nz(action).replace('_', ' ').trim();
        return w.isEmpty() ? "This move" : Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }

    /**
     * What a refusal says where its words cannot be said whole (R172; METHOD-2026-11-05-331): the move's name, as its
     * form is headed ({@link #moveName}), with "not available" - the words the kit's page draws for the act's own label
     * over a fact of the record (joget-spec-kit, tools/acts.py, {@code termOwn}: {@code a.label + ": not available"}).
     */
    static String notAvailable(Map properties, String action) {
        return moveName(properties, action) + ": not available";
    }

    /**
     * The model's words filled from {@code row} where every name they carry is filled, else {@link #notAvailable}
     * (R172): never a sentence with a hole where its subject stood.
     */
    static String wholeOrNotAvailable(String words, FormRow row, String from, Map<String, String[]> wording,
                                      FormDataDao dao, Map properties, String action) {
        String whole = filledWhole(words, row, from, wording, dao, properties);     // 1.17.0: and through a reference
        return whole != null ? whole : notAvailable(properties, action);
    }

    /**
     * The model's words with each {@code {attribute}} filled from the row, or null where a name the words carry is empty
     * on the row (R172): the attribute absent, empty, or made only of what the kit's page reads as space
     * ({@link TransitionGuard#blank}, R181). A code is said by its words where a line of {@code words} names its
     * attribute (1.15.0): {@code from} is the record the row is of - {@link #THIS}, or the other record a term names -
     * and {@code wording} the lines of {@code words}; {@link #worded} says a code that is not empty by words that are
     * not, or as stored; an attribute no line names is filled as stored. The filling is the guard's one filling of a
     * text's names, {@link TransitionGuard#fillNames} (R181), which a template's content is filled by too.
     */
    static String filledWhole(String words, FormRow row, String from, Map<String, String[]> wording,
                              FormDataDao dao) {
        return filledWhole(words, row, from, wording, dao, null);
    }

    /**
     * {@link #filledWhole}, with the guard's {@code properties} (1.17.0; R249): a name of two parts,
     * {@code {<ref>.<attribute>}}, is filled with the attribute of the record the row's reference {@code <ref>} names,
     * read through {@code references} and {@code records} as the guard judged the row ({@link TransitionGuard.Referred};
     * {@code from} is the row's record), and said by its words where a line of {@code words} names
     * {@code <from>|<ref>.<attribute>}. Where the properties are not given, the row is the record moved, or the record
     * cannot be read, the name is empty, and the words are not said whole (null). A name of one part is filled as before.
     */
    static String filledWhole(String words, FormRow row, String from, Map<String, String[]> wording,
                              FormDataDao dao, Map properties) {
        TransitionGuard.Referred refs = properties == null || from == null || from.isEmpty() || THIS.equals(from)
                ? null : new TransitionGuard.Referred(properties, dao, from);
        return TransitionGuard.fillNames(words, name -> {
            int dot = name.indexOf('.');
            String v;
            if (dot < 0) {
                v = row == null ? null : row.getProperty(name);
            } else {
                FormRow to = refs == null || row == null ? null : refs.of(row, name.substring(0, dot));
                v = to == null ? null : to.getProperty(name.substring(dot + 1));
            }
            String[] how = wording == null ? null : wording.get(from + "|" + name);
            return v == null || how == null ? v : worded(v, how, dao);
        }, null);
    }

    /**
     * The words of a refusal for a failed term the model gives no words (1.7.0): the move's name
     * and the failed term, filled from the record - for a term over the record, the value the
     * record holds; for a term {@code none(...)}, the count of the other record's rows that break
     * it, as the guard counted them. From 1.16.1 (R181) the refusal says {@link #notAvailable}, as the page does, and
     * these words are written to the server's log beside it.
     */
    static String guardWords(String move, String term, String fail, FormRow record) {
        String t = nz(term).trim();
        String[] p = t.split("\\s+", 3);
        if (!TransitionGuard.isOther(t) && p.length == 3) {
            String held = record == null ? null : record.getProperty(p[0]);
            String now = held == null || held.trim().isEmpty() ? "empty" : held.trim();
            return move + " is refused: " + words(p[0]) + " must " + opWords(p[1]) + " "
                    + p[2] + ", and it is " + now + ".";
        }
        Matcher n = TransitionGuard.OTHER.matcher(t);
        Matcher c = Pattern.compile("\\((\\d+) row\\(s\\) of [^)]+\\)\\s*$").matcher(nz(fail));
        String found = c.find() ? c.group(1) : null;
        if (n.matches() && "some".equals(n.group(1))) {
            // 1.12.0: the counterpart, a row that must be there
            return move + " is refused: it is made only where there is a " + words(n.group(2))
                    + " where " + conditionWords(n.group(3))
                    + ("0".equals(found) ? ", and none is found." : ".");
        }
        if (n.matches()) {
            return move + " is refused: it is made only while there is no " + words(n.group(2))
                    + " where " + conditionWords(n.group(3))
                    + (found == null ? "." : ", and " + found + " " + (found.equals("1") ? "is" : "are")
                       + " found.");
        }
        return move + " is refused: the condition " + t + " does not hold.";
    }

    /**
     * A condition in words: {@code = this} as "is this record" and identifiers as words, exactly as before 1.13.0 for a
     * condition with no comparison of two attributes; with one (1.13.0; METHOD-2026-11-05-133, R75), each such comparison
     * as words - "disputed amount is at least this record's outstanding amount", "amount written off is more than its
     * amount outstanding" - and every other part as before.
     */
    static String conditionWords(String cond) {
        List<String> parts = TransitionGuard.andTerms(cond);
        boolean any = false;
        for (String p : parts)
            any |= TransitionGuard.PAIR.matcher(p).matches() || TransitionGuard.AMOUNT.matcher(p).matches()   // 1.14.0
                    || TransitionGuard.PAIR_REF.matcher(p).matches();                                     // 1.17.0
        if (!any) return cond.replace(" = this", " is this record").replace('_', ' ');
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            Matcher q = TransitionGuard.PAIR.matcher(p);
            Matcher n = TransitionGuard.AMOUNT.matcher(p);            // 1.14.0: an attribute and a number
            Matcher r = TransitionGuard.PAIR_REF.matcher(p);          // 1.17.0: through a reference of the row
            sb.append(sb.length() == 0 ? "" : " and ");
            if (n.matches()) {
                sb.append(words(n.group(1))).append(' ').append(pairWords(n.group(2))).append(' ').append(n.group(3));
            } else if (q.matches()) {
                sb.append(words(q.group(1))).append(' ').append(pairWords(q.group(2))).append(' ')
                  .append(q.group(3) == null ? "its " : "this record's ").append(words(q.group(4)));
            } else if (r.matches() && !"this".equals(r.group(3))) {
                sb.append(words(r.group(1))).append(' ').append(pairWords(r.group(2))).append(" its ")
                  .append(words(r.group(3))).append("'s ").append(words(r.group(4)));
            } else {
                sb.append(p.replace(" = this", " is this record").replace('_', ' '));
            }
        }
        return sb.toString();
    }

    private static String pairWords(String op) {
        switch (op) {
            case "eq": return "is";
            case "ne": return "is not";
            case "gt": return "is more than";
            case "lt": return "is less than";
            case "ge": return "is at least";
            case "le": return "is at most";
            default:   return op;
        }
    }

    /** An identifier as words: {@code write_off} as {@code write off}. */
    private static String words(String id) { return nz(id).replace('_', ' ').trim(); }

    private static String opWords(String op) {
        switch (op) {
            case "eq": return "be";
            case "ne": return "not be";
            case "gt": return "be more than";
            case "lt": return "be less than";
            case "ge": return "be at least";
            case "le": return "be at most";
            default:   return op;
        }
    }

    /** The first row of the other record that breaks a term {@code none(...)}, or null. */
    static FormRow breaker(String term, FormRow record, Map properties, FormDataDao dao) {
        return breaker(term, record, properties, dao, null);
    }

    /** {@link #breaker}, with the move's day a comparison with today reads (1.12.0); a term some(...) has none. */
    static FormRow breaker(String term, FormRow record, Map properties, FormDataDao dao, String today) {
        return breaker(term, record, properties, dao, today, null);
    }

    /**
     * {@link #breaker}, read in a stated order (1.15.0; METHOD-2026-11-05-185, R99): with {@code firstBy} an attribute
     * of the other record, the first row by it, ascending, as the database orders it - FormDataDao.find's
     * {@code sort}, which wflow-core 9.0.7 writes as {@code ORDER BY e.customProperties.<attribute>} for a column of
     * the form and reads only where the condition holds no order of its own (FormDataDaoImpl.internalFind). With
     * none, the first row the platform returns, as before.
     */
    static FormRow breaker(String term, FormRow record, Map properties, FormDataDao dao, String today,
                           String firstBy) {
        Matcher m = TransitionGuard.OTHER.matcher(term.trim());
        if (!m.matches() || !"none".equals(m.group(1))) return null;
        String[] place = TransitionGuard.record(properties, m.group(2));
        if (place == null) return null;
        String self = TransitionGuard.thisValue(properties, record, record.getId());
        List<Object> params = new ArrayList<Object>();
        List<String[]> pairs = new ArrayList<String[]>();          // 1.13.0: the comparisons of two attributes
        String cond = TransitionGuard.condition(m.group(3), self, today, params, pairs);
        if (cond == null) return null;
        try {
            String sort = firstBy == null || !firstBy.trim().matches("[A-Za-z0-9_]+") ? null : firstBy.trim();
            if (!pairs.isEmpty()) {                                 // 1.13.0: the first row found that meets them
                // 1.15.0 (METHOD-2026-11-05-185, R99): found in the order the kit states (firstBy), where it states one
                FormRowSet all = dao.find(place[0], place[1], cond, params.toArray(),
                        sort, sort == null ? null : Boolean.FALSE, null, null);
                // 1.17.0: a comparison through a reference of the row reads the record it names, as the guard does
                TransitionGuard.Referred refs = new TransitionGuard.Referred(properties, dao, m.group(2));
                if (all != null)
                    for (FormRow r : all) if (Boolean.TRUE.equals(TransitionGuard.meets(pairs, r, record, refs))) return r;
                return null;
            }
            FormRowSet rows = dao.find(place[0], place[1], cond, params.toArray(),
                    sort, sort == null ? null : Boolean.FALSE, 0, 1);
            return rows == null || rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            LogUtil.error(CN, e, "move-refusal: the row that breaks '" + term + "' could not be read");
            return null;
        }
    }

    /** RequireGuard's own words where a requirement gives none (joget-require-guard, checkExists), so that the history
     *  says what the page says (1.12.0). */
    static final String NO_KEY = "This action requires a related record, and this one has no key to look it up by.";
    static final String NOT_RUN = "This action requires a related record, and the check could not be run.";
    static final String NOT_FOUND = "This action requires a related record that does not exist.";

    /**
     * The move's requirement (1.12.0; METHOD-2026-11-05-97, R55, G-e): {@code line} is the kit's {@code requires}, the
     * move's own rule of the root guard's {@code exists}, eight fields joined by {@code |} -
     * {@code actionField|move|form|table|their|ours|where|message} - judged as RequireGuard judges that rule: the rows
     * of {@code table}, read through {@code form}, whose {@code their} holds the record's {@code ours} (the record's
     * row id where {@code ours} is {@code id} or {@code record_id}, the page's field the kit fills from it) and that
     * meet {@code where}, counted. None found, no value to look them up by, or a count that cannot be made refuses.
     * Returns the requirement's words ({@code message}, else RequireGuard's own), or null where it holds, or where no
     * line names the move {@code action}.
     */
    static String requiresFails(String line, String action, FormRow record, FormDataDao dao) {
        if (line == null || line.trim().isEmpty() || record == null) return null;
        String[] p = line.trim().split("\\|", 8);
        if (p.length < 8 || !p[1].trim().equals(action)) return null;
        String form = p[2].trim(), table = p[3].trim(), their = p[4].trim(), ours = p[5].trim();
        String where = p[6].trim(), message = p[7].trim();
        if (form.isEmpty() || table.isEmpty() || their.isEmpty() || ours.isEmpty()) return null;
        String value = "id".equals(ours) || "record_id".equals(ours) ? record.getId() : record.getProperty(ours);
        if (value == null || value.trim().isEmpty()) return message.isEmpty() ? NO_KEY : message;
        String cond = "WHERE e.customProperties." + their + " = ?1" + (where.isEmpty() ? "" : " AND (" + where + ")");
        Long n;
        try {
            n = dao.count(form, table, cond, new Object[]{value.trim()});
        } catch (Exception e) {               // REFUSE, as the root guard does: a requirement not counted is not met
            LogUtil.error(CN, e, "move-refusal: the requirement could not be counted on '" + table + "' - refusing");
            return message.isEmpty() ? NOT_RUN : message;
        }
        return n == null || n == 0L ? (message.isEmpty() ? NOT_FOUND : message) : null;
    }

    /** Whether the error a field already holds includes {@code words} (1.12.0): words said once, never twice. */
    static boolean saidAlready(String already, String words) {
        return already != null && words != null && !words.isEmpty() && already.contains(words);
    }

    /** The words of each condition, one line {@code <condition>|<words>}; a line without both is skipped. */
    static Map<String, String> refusals(String lines) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (lines == null) return out;
        for (String line : lines.split("\\r?\\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            String when = line.substring(0, bar).trim();
            String says = line.substring(bar + 1).trim();
            if (!when.isEmpty() && !says.isEmpty()) out.put(when, says);
        }
        return out;
    }

    /** The record moved, as a line of {@code words} names it (1.15.0). */
    static final String THIS = "this";

    /** The other record a term {@code none(...)} or {@code some(...)} names, or "" (1.15.0). */
    static String otherRecord(String term) {
        Matcher m = TransitionGuard.OTHER.matcher(term == null ? "" : term.trim());
        return m.matches() ? m.group(2) : "";
    }

    /**
     * The lines of {@code words} (1.15.0), keyed {@code <record>|<attribute>}: the rest of the line's fields, the
     * first of them {@code =} (the codes and their words, fixed) or {@code @} (a list read from its table). A line
     * of another shape is skipped, and its attribute is then filled as stored.
     */
    static Map<String, String[]> wording(String lines) {
        Map<String, String[]> out = new LinkedHashMap<String, String[]>();
        if (lines == null) return out;
        for (String line : lines.split("\\r?\\n")) {
            String[] p = line.trim().split("\\|", -1);
            if (p.length < 4 || p[0].trim().isEmpty() || p[1].trim().isEmpty()) continue;
            String how = p[2].trim();
            boolean fixed = "=".equals(how) && p.length == 4;
            boolean list = "@".equals(how) && p.length == 7 && !p[3].trim().isEmpty()
                    && p[4].trim().matches("[A-Za-z0-9_]+") && p[5].trim().matches("[A-Za-z0-9_]+")
                    && p[6].trim().matches("[A-Za-z0-9_]+");
            if (!fixed && !list) continue;
            String[] rest = new String[p.length - 2];
            for (int i = 2; i < p.length; i++) rest[i - 2] = p[i].trim();
            out.put(p[0].trim() + "|" + p[1].trim(), rest);
        }
        return out;
    }

    /**
     * A stored code as its words (1.15.0), by the line of {@code words} for its attribute, {@code how}: the words
     * fixed when the application was generated, or those the list's own table holds now for the code, read through
     * the list's form. The value as stored where it is empty, where the list holds no such code or no words for it,
     * and where the list cannot be read: a refusal is never left unsaid for want of a label.
     */
    static String worded(String value, String[] how, FormDataDao dao) {
        String code = value == null ? "" : value.trim();
        if (code.isEmpty() || how == null || how.length < 2) return value;
        try {
            if ("=".equals(how[0])) {
                for (String pair : how[1].split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0 || !code.equals(decode(pair.substring(0, eq)))) continue;
                    String w = decode(pair.substring(eq + 1)).trim();
                    return w.isEmpty() ? value : w;
                }
            } else if ("@".equals(how[0]) && how.length == 5 && dao != null) {
                FormRowSet rows = dao.find(how[1], how[2], "WHERE e.customProperties." + how[3] + " = ?1",
                        new Object[]{code}, null, null, 0, 1);
                String w = rows == null || rows.isEmpty() ? null : rows.get(0).getProperty(how[4]);
                if (w != null && !w.trim().isEmpty()) return w.trim();
            }
        } catch (Exception e) {                       // noqa: said as stored; the refusal still stands
            LogUtil.error(CN, e, "move-refusal: the words of '" + code + "' could not be read - said as stored");
        }
        return value;
    }

    private static String decode(String s) throws java.io.UnsupportedEncodingException {
        return java.net.URLDecoder.decode(s, "UTF-8");
    }

    private static String str(Map p, String k) {
        Object v = p == null ? null : p.get(k);
        return v == null ? "" : v.toString().trim();
    }

    private static String nz(String s) { return s == null ? "" : s; }
}
