package io.github.duxanator.whocalls;

import java.util.ArrayList;
import java.util.List;

/** Text only. A number is never interpolated into markup or read as a single large integer. */
final class CallerText {
    enum Mode {
        FULL("Весь номер"), LAST("Последние 4 цифры"), NOTICE("«Неизвестный номер»"),
        BOTH("«Неизвестный» и 4 цифры"), QUIET("Не озвучивать");
        final String label;
        Mode(String label) { this.label = label; }
    }

    private static final String[] SMALL = {
            "ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
            "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
            "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"
    };
    private static final String[] TENS = {"", "", "двадцать", "тридцать", "сорок", "пятьдесят",
            "шестьдесят", "семьдесят", "восемьдесят", "девяносто"};
    private static final String[] HUNDREDS = {"", "сто", "двести", "триста", "четыреста",
            "пятьсот", "шестьсот", "семьсот", "восемьсот", "девятьсот"};

    static String phrase(String name, String number, boolean hidden, Mode mode) {
        if (hidden) return "Номер скрыт";
        if (name != null && !name.trim().isEmpty()) return name;
        String digits = digits(number);
        if (digits.isEmpty()) return "";
        String tail = pairs(digits.substring(Math.max(0, digits.length() - 4)));
        return switch (mode) {
            case FULL -> full(number.trim().startsWith("+"), digits);
            case LAST -> tail;
            case NOTICE -> "Неизвестный номер";
            case BOTH -> "Неизвестный, " + tail;
            case QUIET -> "";
        };
    }

    static String digits(String number) {
        if (number == null) return "";
        StringBuilder out = new StringBuilder(16);
        for (int i = 0; i < number.length() && out.length() < 24; i++) {
            int n = Character.digit(number.charAt(i), 10);
            if (n >= 0) out.append(n);
        }
        return out.toString();
    }

    static String identity(String number) {
        String d = digits(number);
        return d.length() == 11 && d.startsWith("8") ? "7" + d.substring(1) : d;
    }

    private static String full(boolean plus, String d) {
        String start = plus ? "плюс " : "";
        if (d.length() == 11 && (d.startsWith("7") || (d.startsWith("8") && !plus))) {
            return start + group(d.substring(0, 1)) + ", " + local(d.substring(1));
        }
        if (d.length() == 10 && !plus) return local(d);
        return start + pairs(d);
    }

    private static String local(String d) {
        return group(d.substring(0, 3)) + ", " + group(d.substring(3, 6)) + ", " + pairs(d.substring(6));
    }

    private static String pairs(String d) {
        List<String> groups = new ArrayList<>();
        int first = d.length() % 2 == 0 ? 2 : 1;
        for (int i = 0, end = first; end <= d.length(); i = end, end += 2) {
            groups.add(group(d.substring(i, end)));
        }
        return String.join(", ", groups);
    }

    private static String group(String d) {
        if (d.length() > 1 && d.charAt(0) == '0') return "ноль " + group(d.substring(1));
        int n = Integer.parseInt(d);
        if (n < 20) return SMALL[n];
        if (n < 100) return TENS[n / 10] + (n % 10 == 0 ? "" : " " + SMALL[n % 10]);
        return HUNDREDS[n / 100] + (n % 100 == 0 ? "" : " " + group(Integer.toString(n % 100)));
    }
}
