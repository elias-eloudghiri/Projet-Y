package com.example.back.story.pdf;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Matches the names written in a PDF to the declared characters (docs/convention-pdf.md, section
 * 3): normalization, precision between parentheses, and the special forms (« Tout le monde », « X
 * et Y », « ??? (Nom) »).
 */
final class CharacterResolver {

    static final String HIDDEN = "???";

    private static final Pattern PRECISION = Pattern.compile("^(.+?)\\s*\\((.*)\\)$");
    private static final Pattern CHORUS =
            Pattern.compile("^tout le monde(?:\\s+sauf\\s+(.+))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LIST_SEPARATOR =
            Pattern.compile("\\s*,\\s*|\\s+et\\s+", Pattern.CASE_INSENSITIVE);

    /** Normalized name → index in the declared list. */
    private final Map<String, Integer> indexes = new HashMap<>();

    private final List<String> names;

    /**
     * Who speaks, as indexes in the declared list.
     *
     * @param named characters explicitly named (for the « never speaks » warning)
     */
    record Speaker(
            List<Integer> characters,
            String label,
            String note,
            List<Integer> excluded,
            Set<Integer> named) {}

    /**
     * @param unknown names that are not declared, each with its closest declared name (or null)
     */
    record Resolution(Speaker speaker, Map<String, String> unknown) {

        boolean resolved() {
            return speaker != null;
        }
    }

    CharacterResolver(List<String> names) {
        this.names = List.copyOf(names);
        for (int i = 0; i < names.size(); i++) {
            indexes.putIfAbsent(key(names.get(i)), i);
        }
    }

    List<String> names() {
        return names;
    }

    /** Leading and trailing spaces, a final « : », repeated spaces removed. */
    static String normalize(String text) {
        String result = text.replace('\u00A0', ' ').replaceAll("\\s+", " ").strip();
        while (result.endsWith(":")) {
            result = result.substring(0, result.length() - 1).strip();
        }
        return result;
    }

    static String key(String name) {
        return normalize(name).toLowerCase(Locale.ROOT);
    }

    /** Whether the text, once normalized, is exactly a declared character. */
    boolean isDeclared(String text) {
        return !normalize(text).isEmpty() && indexes.containsKey(key(text));
    }

    Resolution resolve(String text) {
        String name = normalize(text);
        Map<String, String> unknown = new LinkedHashMap<>();
        Speaker speaker = resolve(name, unknown);
        return new Resolution(unknown.isEmpty() ? speaker : null, unknown);
    }

    private Speaker resolve(String name, Map<String, String> unknown) {
        // A declared name prevails over the special forms.
        Integer index = indexes.get(key(name));
        if (index != null) {
            return single(index, null, null);
        }
        Matcher precision = PRECISION.matcher(name);
        if (precision.matches()) {
            String base = precision.group(1).strip();
            String inner = normalize(precision.group(2));
            if (base.equals(HIDDEN) && !inner.isEmpty()) {
                Integer hidden = lookup(inner, unknown);
                return hidden == null ? null : single(hidden, HIDDEN, null);
            }
            Speaker speaker = resolveWithoutPrecision(base, unknown);
            if (speaker == null || inner.isEmpty()) {
                return speaker;
            }
            return new Speaker(
                    speaker.characters(),
                    speaker.label(),
                    inner,
                    speaker.excluded(),
                    speaker.named());
        }
        return resolveWithoutPrecision(name, unknown);
    }

    private Speaker resolveWithoutPrecision(String name, Map<String, String> unknown) {
        Integer index = indexes.get(key(name));
        if (index != null) {
            return single(index, null, null);
        }
        Matcher chorus = CHORUS.matcher(name);
        if (chorus.matches()) {
            List<Integer> excluded = new ArrayList<>();
            if (chorus.group(1) != null) {
                for (String part : LIST_SEPARATOR.split(chorus.group(1).strip())) {
                    Integer except = lookup(part, unknown);
                    if (except != null && !excluded.contains(except)) {
                        excluded.add(except);
                    }
                }
            }
            List<Integer> all =
                    IntStream.range(0, names.size())
                            .filter(i -> !excluded.contains(i))
                            .boxed()
                            .toList();
            return new Speaker(
                    all,
                    name,
                    null,
                    excluded.isEmpty() ? null : List.copyOf(excluded),
                    Set.copyOf(excluded));
        }
        String[] parts = LIST_SEPARATOR.split(name);
        if (parts.length >= 2) {
            Set<Integer> characters = new LinkedHashSet<>();
            for (String part : parts) {
                Integer character = lookup(part, unknown);
                if (character != null) {
                    characters.add(character);
                }
            }
            List<Integer> list = List.copyOf(characters);
            return new Speaker(list, null, null, null, Set.copyOf(list));
        }
        lookup(name, unknown);
        return null;
    }

    private Integer lookup(String part, Map<String, String> unknown) {
        String name = normalize(part);
        Integer index = indexes.get(key(name));
        if (index == null) {
            unknown.put(name, suggestion(name).orElse(null));
        }
        return index;
    }

    private Speaker single(int index, String label, String note) {
        return new Speaker(List.of(index), label, note, null, Set.of(index));
    }

    /** The closest declared name, if close enough to be a typing mistake. */
    Optional<String> suggestion(String name) {
        String target = key(name);
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (String candidate : names) {
            int distance = distance(target, key(candidate));
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best != null && bestDistance <= Math.max(2, target.length() / 3)
                ? Optional.of(best)
                : Optional.empty();
    }

    /**
     * The character names a name line of the PDF refers to, without any declared list: used to
     * pre-fill the import form.
     *
     * @param standalone normalized keys of the names written alone somewhere in the PDF, so that «
     *     Yann et Rouge » is split only if Yann and Rouge also speak alone
     */
    static List<String> candidates(String text, Set<String> standalone) {
        String name = normalize(text);
        if (name.isEmpty()) {
            return List.of();
        }
        Matcher precision = PRECISION.matcher(name);
        if (precision.matches()) {
            String base = precision.group(1).strip();
            String inner = normalize(precision.group(2));
            if (base.equals(HIDDEN) && !inner.isEmpty()) {
                return List.of(inner);
            }
            return candidates(base, standalone);
        }
        Matcher chorus = CHORUS.matcher(name);
        if (chorus.matches()) {
            return chorus.group(1) == null
                    ? List.of()
                    : List.of(LIST_SEPARATOR.split(chorus.group(1).strip()));
        }
        String[] parts = LIST_SEPARATOR.split(name);
        if (parts.length >= 2) {
            boolean allAlone = true;
            for (String part : parts) {
                allAlone &= standalone.contains(key(part));
            }
            if (allAlone) {
                return List.of(parts);
            }
        }
        return List.of(name);
    }

    /** Levenshtein distance. */
    static int distance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] =
                        Math.min(
                                Math.min(current[j - 1] + 1, previous[j] + 1),
                                previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }
}
