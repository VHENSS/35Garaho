package zes.grh.compat;
/**
 * Pure-Java Unicode text folding for Legacy1 (API <= 4). java.text.Normalizer is API 9, so
 * this class provides the two normalization forms the reading index actually needs:
 * an NFKC-equivalent compatibility fold and a canonical (NFD) decomposition of Latin
 * diacritics and voiced kana. The tables below are derived from Unicode canonical
 * decomposition data; unsupported compatibility characters pass through unchanged.
 */
public final class TextNormalizer {
    private TextNormalizer() {}

    /** Characters with a canonical decomposition in the Latin ranges the index folds. */
    private static final String LATIN_SRC =
            "\u00C0\u00C1\u00C2\u00C3\u00C4\u00C5\u00C7\u00C8\u00C9\u00CA\u00CB\u00CC\u00CD\u00CE\u00CF\u00D1\u00D2\u00D3\u00D4\u00D5\u00D6\u00D9\u00DA\u00DB\u00DC\u00DD\u00E0\u00E1\u00E2\u00E3\u00E4\u00E5\u00E7\u00E8\u00E9\u00EA\u00EB\u00EC\u00ED\u00EE\u00EF\u00F1\u00F2\u00F3\u00F4\u00F5\u00F6\u00F9\u00FA\u00FB\u00FC\u00FD\u00FF\u0100\u0101\u0102\u0103\u0104\u0105\u0106\u0107\u0108\u0109\u010A\u010B\u010C\u010D\u010E\u010F\u0112\u0113\u0114\u0115\u0116\u0117\u0118\u0119\u011A\u011B\u011C\u011D\u011E\u011F\u0120\u0121\u0122\u0123\u0124\u0125\u0128\u0129\u012A\u012B\u012C\u012D\u012E\u012F\u0130\u0134\u0135"
            + "\u0136\u0137\u0139\u013A\u013B\u013C\u013D\u013E\u0143\u0144\u0145\u0146\u0147\u0148\u014C\u014D\u014E\u014F\u0150\u0151\u0154\u0155\u0156\u0157\u0158\u0159\u015A\u015B\u015C\u015D\u015E\u015F\u0160\u0161\u0162\u0163\u0164\u0165\u0168\u0169\u016A\u016B\u016C\u016D\u016E\u016F\u0170\u0171\u0172\u0173\u0174\u0175\u0176\u0177\u0178\u0179\u017A\u017B\u017C\u017D\u017E\u01A0\u01A1\u01AF\u01B0\u01CD\u01CE\u01CF\u01D0\u01D1\u01D2\u01D3\u01D4\u01D5\u01D6\u01D7\u01D8\u01D9\u01DA\u01DB\u01DC\u01DE\u01DF\u01E0\u01E1\u01E2\u01E3\u01E6\u01E7\u01E8\u01E9\u01EA\u01EB\u01EC\u01ED\u01EE\u01EF\u01F0\u01F4\u01F5"
            + "\u01F8\u01F9\u01FA\u01FB\u01FC\u01FD\u01FE\u01FF\u0200\u0201\u0202\u0203\u0204\u0205\u0206\u0207\u0208\u0209\u020A\u020B\u020C\u020D\u020E\u020F\u0210\u0211\u0212\u0213\u0214\u0215\u0216\u0217\u0218\u0219\u021A\u021B\u021E\u021F\u0226\u0227\u0228\u0229\u022A\u022B\u022C\u022D\u022E\u022F\u0230\u0231\u0232\u0233\u1E00\u1E01\u1E02\u1E03\u1E04\u1E05\u1E06\u1E07\u1E08\u1E09\u1E0A\u1E0B\u1E0C\u1E0D\u1E0E\u1E0F\u1E10\u1E11\u1E12\u1E13\u1E14\u1E15\u1E16\u1E17\u1E18\u1E19\u1E1A\u1E1B\u1E1C\u1E1D\u1E1E\u1E1F\u1E20\u1E21\u1E22\u1E23\u1E24\u1E25\u1E26\u1E27\u1E28\u1E29\u1E2A\u1E2B\u1E2C\u1E2D\u1E2E\u1E2F"
            + "\u1E30\u1E31\u1E32\u1E33\u1E34\u1E35\u1E36\u1E37\u1E38\u1E39\u1E3A\u1E3B\u1E3C\u1E3D\u1E3E\u1E3F\u1E40\u1E41\u1E42\u1E43\u1E44\u1E45\u1E46\u1E47\u1E48\u1E49\u1E4A\u1E4B\u1E4C\u1E4D\u1E4E\u1E4F\u1E50\u1E51\u1E52\u1E53\u1E54\u1E55\u1E56\u1E57\u1E58\u1E59\u1E5A\u1E5B\u1E5C\u1E5D\u1E5E\u1E5F\u1E60\u1E61\u1E62\u1E63\u1E64\u1E65\u1E66\u1E67\u1E68\u1E69\u1E6A\u1E6B\u1E6C\u1E6D\u1E6E\u1E6F\u1E70\u1E71\u1E72\u1E73\u1E74\u1E75\u1E76\u1E77\u1E78\u1E79\u1E7A\u1E7B\u1E7C\u1E7D\u1E7E\u1E7F\u1E80\u1E81\u1E82\u1E83\u1E84\u1E85\u1E86\u1E87\u1E88\u1E89\u1E8A\u1E8B\u1E8C\u1E8D\u1E8E\u1E8F\u1E90\u1E91\u1E92\u1E93"
            + "\u1E94\u1E95\u1E96\u1E97\u1E98\u1E99\u1E9B\u1EA0\u1EA1\u1EA2\u1EA3\u1EA4\u1EA5\u1EA6\u1EA7\u1EA8\u1EA9\u1EAA\u1EAB\u1EAC\u1EAD\u1EAE\u1EAF\u1EB0\u1EB1\u1EB2\u1EB3\u1EB4\u1EB5\u1EB6\u1EB7\u1EB8\u1EB9\u1EBA\u1EBB\u1EBC\u1EBD\u1EBE\u1EBF\u1EC0\u1EC1\u1EC2\u1EC3\u1EC4\u1EC5\u1EC6\u1EC7\u1EC8\u1EC9\u1ECA\u1ECB\u1ECC\u1ECD\u1ECE\u1ECF\u1ED0\u1ED1\u1ED2\u1ED3\u1ED4\u1ED5\u1ED6\u1ED7\u1ED8\u1ED9\u1EDA\u1EDB\u1EDC\u1EDD\u1EDE\u1EDF\u1EE0\u1EE1\u1EE2\u1EE3\u1EE4\u1EE5\u1EE6\u1EE7\u1EE8\u1EE9\u1EEA\u1EEB\u1EEC\u1EED\u1EEE\u1EEF\u1EF0\u1EF1\u1EF2\u1EF3\u1EF4\u1EF5\u1EF6\u1EF7\u1EF8\u1EF9";

    /** Canonical decompositions (base letter + combining mark) parallel to LATIN_SRC. */
    private static final String[] LATIN_DST = new String[] {
        "A\u0300",
        "A\u0301",
        "A\u0302",
        "A\u0303",
        "A\u0308",
        "A\u030A",
        "C\u0327",
        "E\u0300",
        "E\u0301",
        "E\u0302",
        "E\u0308",
        "I\u0300",
        "I\u0301",
        "I\u0302",
        "I\u0308",
        "N\u0303",
        "O\u0300",
        "O\u0301",
        "O\u0302",
        "O\u0303",
        "O\u0308",
        "U\u0300",
        "U\u0301",
        "U\u0302",
        "U\u0308",
        "Y\u0301",
        "a\u0300",
        "a\u0301",
        "a\u0302",
        "a\u0303",
        "a\u0308",
        "a\u030A",
        "c\u0327",
        "e\u0300",
        "e\u0301",
        "e\u0302",
        "e\u0308",
        "i\u0300",
        "i\u0301",
        "i\u0302",
        "i\u0308",
        "n\u0303",
        "o\u0300",
        "o\u0301",
        "o\u0302",
        "o\u0303",
        "o\u0308",
        "u\u0300",
        "u\u0301",
        "u\u0302",
        "u\u0308",
        "y\u0301",
        "y\u0308",
        "A\u0304",
        "a\u0304",
        "A\u0306",
        "a\u0306",
        "A\u0328",
        "a\u0328",
        "C\u0301",
        "c\u0301",
        "C\u0302",
        "c\u0302",
        "C\u0307",
        "c\u0307",
        "C\u030C",
        "c\u030C",
        "D\u030C",
        "d\u030C",
        "E\u0304",
        "e\u0304",
        "E\u0306",
        "e\u0306",
        "E\u0307",
        "e\u0307",
        "E\u0328",
        "e\u0328",
        "E\u030C",
        "e\u030C",
        "G\u0302",
        "g\u0302",
        "G\u0306",
        "g\u0306",
        "G\u0307",
        "g\u0307",
        "G\u0327",
        "g\u0327",
        "H\u0302",
        "h\u0302",
        "I\u0303",
        "i\u0303",
        "I\u0304",
        "i\u0304",
        "I\u0306",
        "i\u0306",
        "I\u0328",
        "i\u0328",
        "I\u0307",
        "J\u0302",
        "j\u0302",
        "K\u0327",
        "k\u0327",
        "L\u0301",
        "l\u0301",
        "L\u0327",
        "l\u0327",
        "L\u030C",
        "l\u030C",
        "N\u0301",
        "n\u0301",
        "N\u0327",
        "n\u0327",
        "N\u030C",
        "n\u030C",
        "O\u0304",
        "o\u0304",
        "O\u0306",
        "o\u0306",
        "O\u030B",
        "o\u030B",
        "R\u0301",
        "r\u0301",
        "R\u0327",
        "r\u0327",
        "R\u030C",
        "r\u030C",
        "S\u0301",
        "s\u0301",
        "S\u0302",
        "s\u0302",
        "S\u0327",
        "s\u0327",
        "S\u030C",
        "s\u030C",
        "T\u0327",
        "t\u0327",
        "T\u030C",
        "t\u030C",
        "U\u0303",
        "u\u0303",
        "U\u0304",
        "u\u0304",
        "U\u0306",
        "u\u0306",
        "U\u030A",
        "u\u030A",
        "U\u030B",
        "u\u030B",
        "U\u0328",
        "u\u0328",
        "W\u0302",
        "w\u0302",
        "Y\u0302",
        "y\u0302",
        "Y\u0308",
        "Z\u0301",
        "z\u0301",
        "Z\u0307",
        "z\u0307",
        "Z\u030C",
        "z\u030C",
        "O\u031B",
        "o\u031B",
        "U\u031B",
        "u\u031B",
        "A\u030C",
        "a\u030C",
        "I\u030C",
        "i\u030C",
        "O\u030C",
        "o\u030C",
        "U\u030C",
        "u\u030C",
        "U\u0308\u0304",
        "u\u0308\u0304",
        "U\u0308\u0301",
        "u\u0308\u0301",
        "U\u0308\u030C",
        "u\u0308\u030C",
        "U\u0308\u0300",
        "u\u0308\u0300",
        "A\u0308\u0304",
        "a\u0308\u0304",
        "A\u0307\u0304",
        "a\u0307\u0304",
        "\u00C6\u0304",
        "\u00E6\u0304",
        "G\u030C",
        "g\u030C",
        "K\u030C",
        "k\u030C",
        "O\u0328",
        "o\u0328",
        "O\u0328\u0304",
        "o\u0328\u0304",
        "\u01B7\u030C",
        "\u0292\u030C",
        "j\u030C",
        "G\u0301",
        "g\u0301",
        "N\u0300",
        "n\u0300",
        "A\u030A\u0301",
        "a\u030A\u0301",
        "\u00C6\u0301",
        "\u00E6\u0301",
        "\u00D8\u0301",
        "\u00F8\u0301",
        "A\u030F",
        "a\u030F",
        "A\u0311",
        "a\u0311",
        "E\u030F",
        "e\u030F",
        "E\u0311",
        "e\u0311",
        "I\u030F",
        "i\u030F",
        "I\u0311",
        "i\u0311",
        "O\u030F",
        "o\u030F",
        "O\u0311",
        "o\u0311",
        "R\u030F",
        "r\u030F",
        "R\u0311",
        "r\u0311",
        "U\u030F",
        "u\u030F",
        "U\u0311",
        "u\u0311",
        "S\u0326",
        "s\u0326",
        "T\u0326",
        "t\u0326",
        "H\u030C",
        "h\u030C",
        "A\u0307",
        "a\u0307",
        "E\u0327",
        "e\u0327",
        "O\u0308\u0304",
        "o\u0308\u0304",
        "O\u0303\u0304",
        "o\u0303\u0304",
        "O\u0307",
        "o\u0307",
        "O\u0307\u0304",
        "o\u0307\u0304",
        "Y\u0304",
        "y\u0304",
        "A\u0325",
        "a\u0325",
        "B\u0307",
        "b\u0307",
        "B\u0323",
        "b\u0323",
        "B\u0331",
        "b\u0331",
        "C\u0327\u0301",
        "c\u0327\u0301",
        "D\u0307",
        "d\u0307",
        "D\u0323",
        "d\u0323",
        "D\u0331",
        "d\u0331",
        "D\u0327",
        "d\u0327",
        "D\u032D",
        "d\u032D",
        "E\u0304\u0300",
        "e\u0304\u0300",
        "E\u0304\u0301",
        "e\u0304\u0301",
        "E\u032D",
        "e\u032D",
        "E\u0330",
        "e\u0330",
        "E\u0327\u0306",
        "e\u0327\u0306",
        "F\u0307",
        "f\u0307",
        "G\u0304",
        "g\u0304",
        "H\u0307",
        "h\u0307",
        "H\u0323",
        "h\u0323",
        "H\u0308",
        "h\u0308",
        "H\u0327",
        "h\u0327",
        "H\u032E",
        "h\u032E",
        "I\u0330",
        "i\u0330",
        "I\u0308\u0301",
        "i\u0308\u0301",
        "K\u0301",
        "k\u0301",
        "K\u0323",
        "k\u0323",
        "K\u0331",
        "k\u0331",
        "L\u0323",
        "l\u0323",
        "L\u0323\u0304",
        "l\u0323\u0304",
        "L\u0331",
        "l\u0331",
        "L\u032D",
        "l\u032D",
        "M\u0301",
        "m\u0301",
        "M\u0307",
        "m\u0307",
        "M\u0323",
        "m\u0323",
        "N\u0307",
        "n\u0307",
        "N\u0323",
        "n\u0323",
        "N\u0331",
        "n\u0331",
        "N\u032D",
        "n\u032D",
        "O\u0303\u0301",
        "o\u0303\u0301",
        "O\u0303\u0308",
        "o\u0303\u0308",
        "O\u0304\u0300",
        "o\u0304\u0300",
        "O\u0304\u0301",
        "o\u0304\u0301",
        "P\u0301",
        "p\u0301",
        "P\u0307",
        "p\u0307",
        "R\u0307",
        "r\u0307",
        "R\u0323",
        "r\u0323",
        "R\u0323\u0304",
        "r\u0323\u0304",
        "R\u0331",
        "r\u0331",
        "S\u0307",
        "s\u0307",
        "S\u0323",
        "s\u0323",
        "S\u0301\u0307",
        "s\u0301\u0307",
        "S\u030C\u0307",
        "s\u030C\u0307",
        "S\u0323\u0307",
        "s\u0323\u0307",
        "T\u0307",
        "t\u0307",
        "T\u0323",
        "t\u0323",
        "T\u0331",
        "t\u0331",
        "T\u032D",
        "t\u032D",
        "U\u0324",
        "u\u0324",
        "U\u0330",
        "u\u0330",
        "U\u032D",
        "u\u032D",
        "U\u0303\u0301",
        "u\u0303\u0301",
        "U\u0304\u0308",
        "u\u0304\u0308",
        "V\u0303",
        "v\u0303",
        "V\u0323",
        "v\u0323",
        "W\u0300",
        "w\u0300",
        "W\u0301",
        "w\u0301",
        "W\u0308",
        "w\u0308",
        "W\u0307",
        "w\u0307",
        "W\u0323",
        "w\u0323",
        "X\u0307",
        "x\u0307",
        "X\u0308",
        "x\u0308",
        "Y\u0307",
        "y\u0307",
        "Z\u0302",
        "z\u0302",
        "Z\u0323",
        "z\u0323",
        "Z\u0331",
        "z\u0331",
        "h\u0331",
        "t\u0308",
        "w\u030A",
        "y\u030A",
        "\u017F\u0307",
        "A\u0323",
        "a\u0323",
        "A\u0309",
        "a\u0309",
        "A\u0302\u0301",
        "a\u0302\u0301",
        "A\u0302\u0300",
        "a\u0302\u0300",
        "A\u0302\u0309",
        "a\u0302\u0309",
        "A\u0302\u0303",
        "a\u0302\u0303",
        "A\u0323\u0302",
        "a\u0323\u0302",
        "A\u0306\u0301",
        "a\u0306\u0301",
        "A\u0306\u0300",
        "a\u0306\u0300",
        "A\u0306\u0309",
        "a\u0306\u0309",
        "A\u0306\u0303",
        "a\u0306\u0303",
        "A\u0323\u0306",
        "a\u0323\u0306",
        "E\u0323",
        "e\u0323",
        "E\u0309",
        "e\u0309",
        "E\u0303",
        "e\u0303",
        "E\u0302\u0301",
        "e\u0302\u0301",
        "E\u0302\u0300",
        "e\u0302\u0300",
        "E\u0302\u0309",
        "e\u0302\u0309",
        "E\u0302\u0303",
        "e\u0302\u0303",
        "E\u0323\u0302",
        "e\u0323\u0302",
        "I\u0309",
        "i\u0309",
        "I\u0323",
        "i\u0323",
        "O\u0323",
        "o\u0323",
        "O\u0309",
        "o\u0309",
        "O\u0302\u0301",
        "o\u0302\u0301",
        "O\u0302\u0300",
        "o\u0302\u0300",
        "O\u0302\u0309",
        "o\u0302\u0309",
        "O\u0302\u0303",
        "o\u0302\u0303",
        "O\u0323\u0302",
        "o\u0323\u0302",
        "O\u031B\u0301",
        "o\u031B\u0301",
        "O\u031B\u0300",
        "o\u031B\u0300",
        "O\u031B\u0309",
        "o\u031B\u0309",
        "O\u031B\u0303",
        "o\u031B\u0303",
        "O\u031B\u0323",
        "o\u031B\u0323",
        "U\u0323",
        "u\u0323",
        "U\u0309",
        "u\u0309",
        "U\u031B\u0301",
        "u\u031B\u0301",
        "U\u031B\u0300",
        "u\u031B\u0300",
        "U\u031B\u0309",
        "u\u031B\u0309",
        "U\u031B\u0303",
        "u\u031B\u0303",
        "U\u031B\u0323",
        "u\u031B\u0323",
        "Y\u0300",
        "y\u0300",
        "Y\u0323",
        "y\u0323",
        "Y\u0309",
        "y\u0309",
        "Y\u0303",
        "y\u0303",
    };

    /** Kana that canonically decompose into a base kana plus a combining dakuten/handakuten. */
    private static final String KANA_SRC =
            "\u304C\u304E\u3050\u3052\u3054\u3056\u3058\u305A\u305C\u305E\u3060\u3062\u3065\u3067\u3069\u3070\u3071\u3073\u3074\u3076\u3077\u3079\u307A\u307C\u307D\u3094\u309E\u30AC\u30AE\u30B0\u30B2\u30B4\u30B6\u30B8\u30BA\u30BC\u30BE\u30C0\u30C2\u30C5\u30C7\u30C9\u30D0\u30D1\u30D3\u30D4\u30D6\u30D7\u30D9\u30DA\u30DC\u30DD\u30F4\u30F7\u30F8\u30F9\u30FA\u30FE";

    /** Canonical kana decompositions parallel to KANA_SRC. */
    private static final String[] KANA_DST = new String[] {
        "\u304B\u3099",
        "\u304D\u3099",
        "\u304F\u3099",
        "\u3051\u3099",
        "\u3053\u3099",
        "\u3055\u3099",
        "\u3057\u3099",
        "\u3059\u3099",
        "\u305B\u3099",
        "\u305D\u3099",
        "\u305F\u3099",
        "\u3061\u3099",
        "\u3064\u3099",
        "\u3066\u3099",
        "\u3068\u3099",
        "\u306F\u3099",
        "\u306F\u309A",
        "\u3072\u3099",
        "\u3072\u309A",
        "\u3075\u3099",
        "\u3075\u309A",
        "\u3078\u3099",
        "\u3078\u309A",
        "\u307B\u3099",
        "\u307B\u309A",
        "\u3046\u3099",
        "\u309D\u3099",
        "\u30AB\u3099",
        "\u30AD\u3099",
        "\u30AF\u3099",
        "\u30B1\u3099",
        "\u30B3\u3099",
        "\u30B5\u3099",
        "\u30B7\u3099",
        "\u30B9\u3099",
        "\u30BB\u3099",
        "\u30BD\u3099",
        "\u30BF\u3099",
        "\u30C1\u3099",
        "\u30C4\u3099",
        "\u30C6\u3099",
        "\u30C8\u3099",
        "\u30CF\u3099",
        "\u30CF\u309A",
        "\u30D2\u3099",
        "\u30D2\u309A",
        "\u30D5\u3099",
        "\u30D5\u309A",
        "\u30D8\u3099",
        "\u30D8\u309A",
        "\u30DB\u3099",
        "\u30DB\u309A",
        "\u30A6\u3099",
        "\u30EF\u3099",
        "\u30F0\u3099",
        "\u30F1\u3099",
        "\u30F2\u3099",
        "\u30FD\u3099",
    };

    /** Half-width katakana FF66..FF9D -> full-width katakana. */
    private static final String HALF_KATA =
            "\uFF66\uFF67\uFF68\uFF69\uFF6A\uFF6B\uFF6C\uFF6D\uFF6E\uFF6F"
            + "\uFF70\uFF71\uFF72\uFF73\uFF74\uFF75\uFF76\uFF77\uFF78\uFF79"
            + "\uFF7A\uFF7B\uFF7C\uFF7D\uFF7E\uFF7F\uFF80\uFF81\uFF82\uFF83"
            + "\uFF84\uFF85\uFF86\uFF87\uFF88\uFF89\uFF8A\uFF8B\uFF8C\uFF8D"
            + "\uFF8E\uFF8F\uFF90\uFF91\uFF92\uFF93\uFF94\uFF95\uFF96\uFF97"
            + "\uFF98\uFF99\uFF9A\uFF9B\uFF9C\uFF9D";
    private static final String FULL_KATA =
            "\u30F2\u30A1\u30A3\u30A5\u30A7\u30A9\u30E3\u30E5\u30E7\u30C3"
            + "\u30FC\u30A2\u30A4\u30A6\u30A8\u30AA\u30AB\u30AD\u30AF\u30B1"
            + "\u30B3\u30B5\u30B7\u30B9\u30BB\u30BD\u30BF\u30C1\u30C4\u30C6"
            + "\u30C8\u30CA\u30CB\u30CC\u30CD\u30CE\u30CF\u30D2\u30D5\u30D8"
            + "\u30DB\u30DE\u30DF\u30E0\u30E1\u30E2\u30E4\u30E6\u30E8\u30E9"
            + "\u30EA\u30EB\u30EC\u30ED\u30EF\u30F3";
    private static final String HALF_PUNCT = "\uFF61\uFF62\uFF63\uFF64\uFF65";
    private static final String FULL_PUNCT = "\u3002\u300C\u300D\u3001\u30FB";
    private static final String CIRCLED_DIGITS = "\u2460\u2461\u2462\u2463\u2464\u2465\u2466\u2467\u2468\u2469"
            + "\u246A\u246B\u246C\u246D\u246E\u246F\u2470\u2471\u2472\u2473";

    /** Best-effort NFKC: width folding (ASCII + katakana), spaces, circled digits, ligatures. */
    public static String nfkc(String input) {
        if (input == null) return null;
        StringBuilder out = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch >= '\uFF01' && ch <= '\uFF5E') {
                out.append((char) (ch - 0xFEE0));
                continue;
            }
            if (ch == '\u3000' || ch == '\u00A0' || (ch >= '\u2000' && ch <= '\u200B')) {
                out.append(' ');
                continue;
            }
            if (ch >= '\uFF61' && ch <= '\uFF65') {
                out.append(FULL_PUNCT.charAt(HALF_PUNCT.indexOf(ch)));
                continue;
            }
            if (ch >= '\uFF66' && ch <= '\uFF9D') {
                out.append(FULL_KATA.charAt(HALF_KATA.indexOf(ch)));
                continue;
            }
            if (ch == '\uFF9E' || ch == '\uFF9F' || ch == '\u3099' || ch == '\u309A') {
                char mark = (ch == '\uFF9E') ? '\u3099' : ((ch == '\uFF9F') ? '\u309A' : ch);
                if (out.length() > 0) {
                    char composed = composeKana(out.charAt(out.length() - 1), mark);
                    if (composed != 0) {
                        out.setCharAt(out.length() - 1, composed);
                        continue;
                    }
                }
                out.append(mark);
                continue;
            }
            if (ch == '\uFFE0') { out.append('\u00A2'); continue; }
            if (ch == '\uFFE1') { out.append('\u00A3'); continue; }
            if (ch == '\uFFE2') { out.append('\u00AC'); continue; }
            if (ch == '\uFFE3') { out.append('\u00AF'); continue; }
            if (ch == '\uFFE4') { out.append('\u00A6'); continue; }
            if (ch == '\uFFE5') { out.append('\u00A5'); continue; }
            if (ch == '\uFFE6') { out.append('\u20A9'); continue; }
            if (ch >= '\u2460' && ch <= '\u2473') {
                out.append(String.valueOf(ch - '\u2460' + 1));
                continue;
            }
            if (ch == '\u24EA') { out.append('0'); continue; }
            if (ch == '\u212B') { out.append('\u00C5'); continue; }
            if (ch == '\u2126') { out.append('\u03A9'); continue; }
            if (ch == '\u00B5') { out.append('\u03BC'); continue; }
            if (ch == '\uFB00') { out.append("ff"); continue; }
            if (ch == '\uFB01') { out.append("fi"); continue; }
            if (ch == '\uFB02') { out.append("fl"); continue; }
            if (ch == '\uFB03') { out.append("ffi"); continue; }
            if (ch == '\uFB04') { out.append("ffl"); continue; }
            if (ch == '\uFB05' || ch == '\uFB06') { out.append("st"); continue; }
            // Remaining single-character compatibility folds (digraphs, long s, etc.).
            if (ch == '\u01C4') { out.append("D\u017D"); continue; }
            if (ch == '\u01C5') { out.append("D\u017E"); continue; }
            if (ch == '\u01C6') { out.append("d\u017E"); continue; }
            if (ch == '\u01C7') { out.append("LJ"); continue; }
            if (ch == '\u01C8') { out.append("Lj"); continue; }
            if (ch == '\u01C9') { out.append("lj"); continue; }
            if (ch == '\u01CA') { out.append("NJ"); continue; }
            if (ch == '\u01CB') { out.append("Nj"); continue; }
            if (ch == '\u01CC') { out.append("nj"); continue; }
            if (ch == '\u01F1') { out.append("DZ"); continue; }
            if (ch == '\u01F2') { out.append("Dz"); continue; }
            if (ch == '\u01F3') { out.append("dz"); continue; }
            if (ch == '\u0132') { out.append("IJ"); continue; }
            if (ch == '\u0133') { out.append("ij"); continue; }
            if (ch == '\u013F') { out.append("L\u00B7"); continue; }
            if (ch == '\u0140') { out.append("l\u00B7"); continue; }
            if (ch == '\u0149') { out.append("\u02BCn"); continue; }
            if (ch == '\u017F') { out.append('s'); continue; }
            if (ch == '\u1E9A') { out.append("a\u02BE"); continue; }
            if (ch == '\u1E9B') { out.append('\u1E61'); continue; }
            if (ch == '\u309B') { out.append(' ').append('\u3099'); continue; }
            if (ch == '\u309C') { out.append(' ').append('\u309A'); continue; }
            if (ch == '\u309F') { out.append("\u3088\u308A"); continue; }
            if (ch == '\u30FF') { out.append("\u30B3\u30C8"); continue; }
            if (ch == '\uFF5F') { out.append('\u2985'); continue; }
            if (ch == '\uFF60') { out.append('\u2986'); continue; }
            out.append(ch);
        }
        return out.toString();
    }

    /** Canonical decomposition for Latin diacritics and voiced kana; other chars pass through. */
    public static String nfd(String input) {
        if (input == null) return null;
        StringBuilder out = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            int li = LATIN_SRC.indexOf(ch);
            if (li >= 0) {
                out.append(LATIN_DST[li]);
                continue;
            }
            int ki = KANA_SRC.indexOf(ch);
            if (ki >= 0) {
                out.append(KANA_DST[ki]);
                continue;
            }
            out.append(ch);
        }
        return out.toString();
    }

    /** Composes a base kana with a combining dakuten/handakuten, or returns 0 if not composable. */
    private static char composeKana(char base, char mark) {
        for (int i = 0; i < KANA_SRC.length(); i++) {
            String d = KANA_DST[i];
            if (d.length() == 2 && d.charAt(0) == base && d.charAt(1) == mark) {
                return KANA_SRC.charAt(i);
            }
        }
        return 0;
    }
}
