package bootoverlay;

import java.util.Comparator;

/**
 * Natural ordering for file names: {@code frame2.png} sorts before {@code frame10.png}.
 *
 * <p>Plain lexicographic order is useless for image sequences, and zero padded names are common
 * but not guaranteed, so both styles have to work.</p>
 */
public final class NaturalOrder implements Comparator<String> {
    public static final NaturalOrder INSTANCE = new NaturalOrder();

    private NaturalOrder() {
    }

    @Override
    public int compare(String left, String right) {
        if (left == null) {
            return right == null ? 0 : -1;
        }
        if (right == null) {
            return 1;
        }
        int i = 0;
        int j = 0;
        int lengthLeft = left.length();
        int lengthRight = right.length();
        while (i < lengthLeft && j < lengthRight) {
            char a = left.charAt(i);
            char b = right.charAt(j);
            if (isDigit(a) && isDigit(b)) {
                int startA = i;
                int startB = j;
                while (i < lengthLeft && isDigit(left.charAt(i))) {
                    i++;
                }
                while (j < lengthRight && isDigit(right.charAt(j))) {
                    j++;
                }
                String numberA = stripLeadingZeros(left.substring(startA, i));
                String numberB = stripLeadingZeros(right.substring(startB, j));
                if (numberA.length() != numberB.length()) {
                    return numberA.length() - numberB.length();
                }
                int diff = numberA.compareTo(numberB);
                if (diff != 0) {
                    return diff;
                }
                continue;
            }
            if (a != b) {
                char lowerA = Character.toLowerCase(a);
                char lowerB = Character.toLowerCase(b);
                if (lowerA != lowerB) {
                    return lowerA - lowerB;
                }
                // Same letter in a different case: keep comparing numbers, the final
                // compareTo() breaks the tie so "Frame10" still sorts after "frame2".
            }
            i++;
            j++;
        }
        int remainingLeft = lengthLeft - i;
        int remainingRight = lengthRight - j;
        if (remainingLeft != remainingRight) {
            return remainingLeft - remainingRight;
        }
        return left.compareTo(right);
    }

    private static String stripLeadingZeros(String digits) {
        int index = 0;
        while (index < digits.length() - 1 && digits.charAt(index) == '0') {
            index++;
        }
        return digits.substring(index);
    }

    private static boolean isDigit(char value) {
        return value >= '0' && value <= '9';
    }
}
