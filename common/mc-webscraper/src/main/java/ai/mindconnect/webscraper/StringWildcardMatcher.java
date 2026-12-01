package ai.mindconnect.webscraper;

public class StringWildcardMatcher {

    /**
     * Whether the text matches the pattern.
     *
     * @param text    The input string to be checked for matching.
     * @param pattern The pattern to be matched against the input string. The pattern is a simple * wildcard pattern
     * @return True if the string matches the pattern, false otherwise.
     */
    public static boolean isMatch(String text, String pattern) {
        int tLen = text.length();
        int pLen = pattern.length();

        int tIdx = 0, pIdx = 0;

        int lastStarIdx = -1;
        int match = 0;

        while (tIdx < tLen) {
            if (pIdx < pLen && (pattern.charAt(pIdx) == text.charAt(tIdx)
                    || pattern.charAt(pIdx) == '*')) {
                if (pattern.charAt(pIdx) == '*') {
                    lastStarIdx = pIdx;
                    match = tIdx;
                    pIdx++;
                } else {
                    pIdx++;
                    tIdx++;
                }
            }
            else if (lastStarIdx != -1) {
                pIdx = lastStarIdx + 1;
                match++;
                tIdx = match;
            }
            else {
                return false;
            }
        }

        // Process the remaining pattern (it can only be trailing '*')
        while (pIdx < pLen && pattern.charAt(pIdx) == '*') {
            pIdx++;
        }

        return pIdx == pLen;
    }

}
