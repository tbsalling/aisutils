package dk.tbsalling.ais.filter;

/**
 * The Maritime Identification Digits of an MMSI: the three digits that tell which country
 * issued it (219 and 220 are Denmark, for instance).
 */
final class Mid {

    private Mid() {
    }

    /**
     * @return the MID, or null when the MMSI has none or is not nine digits long. Follows
     * ITU-R M.585: ships MIDxxxxxx, group calls 0MIDxxxxx, coast stations 00MIDxxxx,
     * SAR aircraft 111MIDxxx, craft associated with a parent ship 98MIDxxxx, aids to navigation 99MIDxxxx.
     */
    static Integer of(long mmsi) {
        if (mmsi <= 0 || mmsi > 999_999_999L)
            return null;
        String digits = String.format("%09d", mmsi);
        int start;
        if (digits.startsWith("111"))
            start = 3;
        else if (digits.startsWith("00") || digits.startsWith("98") || digits.startsWith("99"))
            start = 2;
        else if (digits.startsWith("0"))
            start = 1;
        else if (digits.startsWith("97") || digits.startsWith("8") || digits.startsWith("1"))
            return null; // search and rescue transmitters, handheld radios and the like carry no MID
        else
            start = 0;
        int mid = Integer.parseInt(digits.substring(start, start + 3));
        return mid >= 200 && mid <= 799 ? mid : null;
    }
}
