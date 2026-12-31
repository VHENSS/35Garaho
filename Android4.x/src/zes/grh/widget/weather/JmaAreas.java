package zes.grh.widget.weather;

import zes.grh.compat.Compat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in catalogue of the 58 JMA forecast offices.
 *
 * The office codes and the Japanese/English area names come from JMA's public
 * area master (offices). Each office carries approximate city-centre anchors
 * for its forecast area: the first anchor is the office city and the extra
 * anchors are population centres inside that office's area.
 *
 * When a reverse-geocoded prefecture is provided, the prefecture table narrows
 * the office pool before the nearest anchor is picked; the nearest anchor search
 * also serves as an offline fallback.
 */
public final class JmaAreas {

    public static final class Anchor {
        public final double lat;
        public final double lon;

        public Anchor(double lat, double lon) {
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static final class Area {
        public final String code;
        public final String name;
        public final String enName;
        public final List<Anchor> anchors;

        public Area(String code, String name, String enName, List<Anchor> anchors) {
            this.code = code;
            this.name = name;
            this.enName = enName;
            this.anchors = Collections.unmodifiableList(anchors);
        }

        /** Matches the editor's "name  ·  code" region label in the active language. */
        public String label(String language) {
            return ("en".equals(language) ? enName : name) + "  \u00b7  " + code;
        }
    }

    /** Address fields used to narrow the search; all optional. */
    public static final class Reverse {
        public final String adminArea;
        public final String subAdminArea;
        public final String locality;
        public final String countryCode;

        public Reverse(String adminArea, String subAdminArea, String locality, String countryCode) {
            this.adminArea = adminArea;
            this.subAdminArea = subAdminArea;
            this.locality = locality;
            this.countryCode = countryCode;
        }
    }

    private static final class Prefecture {
        final String ja;
        final String en;
        final List<String> offices;

        Prefecture(String ja, String en, String... offices) {
            this.ja = ja;
            this.en = en;
            this.offices = Collections.unmodifiableList(Arrays.asList(offices));
        }
    }

    private static final class NearestResult {
        final Area area;
        final double km;

        NearestResult(Area area, double km) {
            this.area = area;
            this.km = km;
        }
    }

    /** Points within this distance of an office city prefer that office. */
    private static final double OFFICE_KM = 5.0;

    /** Without a prefecture hint, reject points this far from any Japanese anchor. */
    private static final double MAX_KM = 1500.0;

    private static final List<Area> AREAS;
    private static final Map<String, Area> BY_CODE;
    private static final List<Prefecture> PREFECTURES;

    private static Anchor p(double lat, double lon) {
        return new Anchor(lat, lon);
    }

    private static Area makeArea(String code, String name, String enName, Anchor... anchors) {
        return new Area(code, name, enName, Arrays.asList(anchors));
    }

    static {
        List<Area> list = new ArrayList<Area>(58);
        list.add(makeArea("011000", "\u5b97\u8c37\u5730\u65b9", "Soya",
            p(45.4154, 141.6731), p(45.24, 141.24), p(45.30, 141.04)
        ));
        list.add(makeArea("012000", "\u4e0a\u5ddd\u30fb\u7559\u840c\u5730\u65b9", "Kamikawa Rumoi",
            p(43.7706, 142.3650), p(43.9410, 141.6370), p(44.3557, 142.4633), p(43.7238, 142.0393)
        ));
        list.add(makeArea("013000", "\u7db2\u8d70\u30fb\u5317\u898b\u30fb\u7d0b\u5225\u5730\u65b9", "Abashiri Kitami Mombetsu",
            p(44.0202, 144.2736), p(43.8038, 143.8944), p(44.3565, 143.3544), p(43.9114, 144.6712)
        ));
        list.add(makeArea("014030", "\u5341\u52dd\u5730\u65b9", "Tokachi",
            p(42.9232, 143.1973), p(42.9941, 143.1980), p(43.2444, 143.5538)
        ));
        list.add(makeArea("014100", "\u91e7\u8def\u30fb\u6839\u5ba4\u5730\u65b9", "Kushiro Nemuro",
            p(42.9850, 144.3818), p(43.3300, 145.5828), p(43.5554, 144.9707), p(43.0523, 144.8473)
        ));
        list.add(makeArea("015000", "\u80c6\u632f\u30fb\u65e5\u9ad8\u5730\u65b9", "Iburi Hidaka",
            p(42.3154, 140.9738), p(42.6337, 141.6056), p(42.2808, 142.4433),
            p(42.1684, 142.7685), p(42.4128, 141.1061)
        ));
        list.add(makeArea("016000", "\u77f3\u72e9\u30fb\u7a7a\u77e5\u30fb\u5f8c\u5fd7\u5730\u65b9", "Ishikari Sorachi Shiribeshi",
            p(43.0618, 141.3545), p(43.1907, 140.9945), p(43.1962, 141.7758),
            p(42.9014, 140.7378), p(42.8210, 141.6510), p(43.5575, 141.9100)
        ));
        list.add(makeArea("017000", "\u6e21\u5cf6\u30fb\u6a9c\u5c71\u5730\u65b9", "Oshima Hiyama",
            p(41.7687, 140.7288), p(42.5193, 140.3700), p(41.8692, 140.1275),
            p(41.4301, 140.1100), p(42.4167, 139.8833)
        ));
        list.add(makeArea("020000", "\u9752\u68ee\u770c", "Aomori",
            p(40.8222, 140.7474), p(40.5122, 141.4884), p(40.6031, 140.4641), p(41.2928, 141.2111)
        ));
        list.add(makeArea("030000", "\u5ca9\u624b\u770c", "Iwate",
            p(39.7036, 141.1527), p(39.6414, 141.9573), p(38.9344, 141.1265), p(39.0819, 141.7167)
        ));
        list.add(makeArea("040000", "\u5bae\u57ce\u770c", "Miyagi",
            p(38.2682, 140.8694), p(38.4343, 141.3028), p(38.9083, 141.5704), p(38.0024, 140.6194)
        ));
        list.add(makeArea("050000", "\u79cb\u7530\u770c", "Akita",
            p(39.7200, 140.1027), p(40.2118, 140.0272), p(39.3138, 140.5532), p(40.2714, 140.5642)
        ));
        list.add(makeArea("060000", "\u5c71\u5f62\u770c", "Yamagata",
            p(38.2404, 140.3635), p(38.9144, 139.8365), p(37.9223, 140.1169), p(38.7272, 139.8266)
        ));
        list.add(makeArea("070000", "\u798f\u5cf6\u770c", "Fukushima",
            p(37.7503, 140.4676), p(37.4014, 140.3596), p(37.0504, 140.8876), p(37.4948, 139.9290)
        ));
        list.add(makeArea("080000", "\u8328\u57ce\u770c", "Ibaraki",
            p(36.3418, 140.4468), p(36.5992, 140.6510), p(36.0835, 140.0764), p(36.1783, 139.7550)
        ));
        list.add(makeArea("090000", "\u6803\u6728\u770c", "Tochigi",
            p(36.5551, 139.8828), p(36.3145, 139.8003), p(36.9614, 140.0458), p(36.7199, 139.6982)
        ));
        list.add(makeArea("100000", "\u7fa4\u99ac\u770c", "Gunma",
            p(36.3895, 139.0634), p(36.3219, 139.0033), p(36.4052, 139.4973), p(36.6459, 139.0440)
        ));
        list.add(makeArea("110000", "\u57fc\u7389\u770c", "Saitama",
            p(36.1474, 139.3886), p(35.8617, 139.6455), p(35.9251, 139.4858),
            p(35.7996, 139.4687), p(35.9918, 139.0852), p(36.0650, 139.6660)
        ));
        list.add(makeArea("120000", "\u5343\u8449\u770c", "Chiba",
            p(35.7348, 140.8266), p(35.6074, 140.1065), p(35.8676, 139.9758), p(35.6947, 139.9826),
            p(35.4983, 140.1153), p(35.4300, 139.9545), p(35.3814, 139.9168), p(35.3314, 139.9028),
            p(35.7767, 140.3185), p(34.9964, 139.8666), p(35.1518, 140.3155)
        ));
        list.add(makeArea("130000", "\u6771\u4eac\u90fd", "Tokyo",
            p(35.6895, 139.7619), p(35.6938, 139.7036), p(35.6662, 139.3157),
            p(35.7138, 139.4177), p(35.7877, 139.2748), p(35.5483, 139.4386)
        ));
        list.add(makeArea("140000", "\u795e\u5948\u5ddd\u770c", "Kanagawa",
            p(35.4437, 139.6380), p(35.5308, 139.7029), p(35.5714, 139.3733),
            p(35.4431, 139.3648), p(35.2813, 139.6721), p(35.2645, 139.1523)
        ));
        list.add(makeArea("150000", "\u65b0\u6f5f\u770c", "Niigata",
            p(37.9026, 139.0232), p(37.4463, 138.8512), p(37.1483, 138.2360),
            p(38.0183, 138.3683), p(38.2240, 139.4800)
        ));
        list.add(makeArea("160000", "\u5bcc\u5c71\u770c", "Toyama",
            p(36.6953, 137.2113), p(36.7542, 136.9875), p(36.8275, 137.4091), p(36.4730, 136.9430)
        ));
        list.add(makeArea("170000", "\u77f3\u5ddd\u770c", "Ishikawa",
            p(36.5613, 136.6562), p(37.3906, 136.8991), p(36.4075, 136.4455), p(37.0409, 136.9667)
        ));
        list.add(makeArea("180000", "\u798f\u4e95\u770c", "Fukui",
            p(36.0649, 136.2226), p(35.6450, 136.0550), p(35.9800, 136.4890), p(36.2110, 136.2290)
        ));
        list.add(makeArea("190000", "\u5c71\u68a8\u770c", "Yamanashi",
            p(35.6622, 138.5684), p(35.6105, 138.9402), p(35.4874, 138.8076), p(35.7089, 138.4463)
        ));
        list.add(makeArea("200000", "\u9577\u91ce\u770c", "Nagano",
            p(36.6513, 138.1811), p(36.2380, 137.9720), p(36.4020, 138.2490),
            p(35.5148, 137.8216), p(36.2487, 138.4769)
        ));
        list.add(makeArea("210000", "\u5c90\u961c\u770c", "Gifu",
            p(35.4233, 136.7606), p(36.1461, 137.2523), p(35.3601, 136.6118),
            p(35.4875, 137.5001), p(35.3328, 137.1320)
        ));
        list.add(makeArea("220000", "\u9759\u5ca1\u770c", "Shizuoka",
            p(34.9756, 138.3828), p(34.7108, 137.7261), p(35.0956, 138.8635),
            p(35.1614, 138.6762), p(34.6794, 138.9453), p(34.7686, 138.0144)
        ));
        list.add(makeArea("230000", "\u611b\u77e5\u770c", "Aichi",
            p(35.1815, 136.9066), p(35.0826, 137.1563), p(34.9548, 137.1743),
            p(34.7692, 137.3915), p(35.3037, 136.8025)
        ));
        list.add(makeArea("240000", "\u4e09\u91cd\u770c", "Mie",
            p(34.7186, 136.5058), p(34.9650, 136.6245), p(34.4868, 136.7277),
            p(33.8891, 136.1003), p(35.0662, 136.6890)
        ));
        list.add(makeArea("250000", "\u6ecb\u8cc0\u770c", "Shiga",
            p(35.2744, 136.2594), p(35.0178, 135.8547), p(35.3811, 136.2755), p(35.0167, 135.9600)
        ));
        list.add(makeArea("260000", "\u4eac\u90fd\u5e9c", "Kyoto",
            p(35.0116, 135.7681), p(35.2987, 135.1296), p(35.4744, 135.3861), p(35.0136, 135.5736)
        ));
        list.add(makeArea("270000", "\u5927\u962a\u5e9c", "Osaka",
            p(34.6937, 135.5023), p(34.5733, 135.4828), p(34.7814, 135.4698),
            p(34.8144, 135.6506), p(34.4603, 135.3712), p(34.6280, 135.6008)
        ));
        list.add(makeArea("280000", "\u5175\u5eab\u770c", "Hyogo",
            p(34.6901, 135.1955), p(34.8152, 134.6853), p(34.7333, 135.4064),
            p(35.5446, 134.8200), p(34.3433, 134.8933)
        ));
        list.add(makeArea("290000", "\u5948\u826f\u770c", "Nara",
            p(34.6851, 135.8048), p(34.5094, 135.7927), p(34.3520, 135.6990), p(34.5966, 135.8378)
        ));
        list.add(makeArea("300000", "\u548c\u6b4c\u5c71\u770c", "Wakayama",
            p(34.2305, 135.1708), p(33.7278, 135.3778), p(33.7240, 135.9940), p(34.3147, 135.6100)
        ));
        list.add(makeArea("310000", "\u9ce5\u53d6\u770c", "Tottori",
            p(35.5039, 134.2380), p(35.4314, 133.3309), p(35.4300, 133.8260)
        ));
        list.add(makeArea("320000", "\u5cf6\u6839\u770c", "Shimane",
            p(35.4723, 133.0505), p(35.3669, 132.7547), p(34.8994, 132.0799), p(34.6749, 131.8430)
        ));
        list.add(makeArea("330000", "\u5ca1\u5c71\u770c", "Okayama",
            p(34.6617, 133.9345), p(34.5851, 133.7720), p(35.0691, 133.9948), p(34.9773, 133.4690)
        ));
        list.add(makeArea("340000", "\u5e83\u5cf6\u770c", "Hiroshima",
            p(34.3853, 132.4553), p(34.4864, 133.3624), p(34.2492, 132.5666),
            p(34.8059, 132.8500), p(34.8578, 133.0167)
        ));
        list.add(makeArea("350000", "\u5c71\u53e3\u770c", "Yamaguchi",
            p(33.9578, 130.9416), p(34.1785, 131.4738), p(34.1663, 132.2188),
            p(33.9514, 131.2467), p(34.4080, 131.3992), p(34.3711, 131.1819),
            p(34.0522, 131.5625), p(33.9639, 132.1006)
        ));
        list.add(makeArea("360000", "\u5fb3\u5cf6\u770c", "Tokushima",
            p(34.0658, 134.5593), p(34.1720, 134.6090), p(33.9214, 134.6593), p(34.0260, 133.8070)
        ));
        list.add(makeArea("370000", "\u9999\u5ddd\u770c", "Kagawa",
            p(34.3428, 134.0466), p(34.2894, 133.7977), p(34.1284, 133.6614), p(34.4881, 134.2453)
        ));
        list.add(makeArea("380000", "\u611b\u5a9b\u770c", "Ehime",
            p(33.8417, 132.7660), p(34.0660, 132.9980), p(33.2233, 132.5598),
            p(33.9604, 133.2834), p(33.4631, 132.4241)
        ));
        list.add(makeArea("390000", "\u9ad8\u77e5\u770c", "Kochi",
            p(33.5597, 133.5311), p(33.5754, 133.6416), p(33.4000, 133.2850),
            p(33.5028, 133.9056), p(32.9914, 132.9331)
        ));
        list.add(makeArea("400000", "\u798f\u5ca1\u770c", "Fukuoka",
            p(33.5903, 130.4017), p(33.3193, 130.5083), p(33.0303, 130.4458),
            p(33.6389, 130.6864), p(33.5578, 130.1958), p(33.8833, 130.8753)
        ));
        list.add(makeArea("410000", "\u4f50\u8cc0\u770c", "Saga",
            p(33.2494, 130.2988), p(33.4501, 129.9690), p(33.3776, 130.5060), p(33.1942, 130.0206)
        ));
        list.add(makeArea("420000", "\u9577\u5d0e\u770c", "Nagasaki",
            p(32.7447, 129.8737), p(33.1795, 129.7153), p(32.8444, 130.0533),
            p(33.7497, 129.6906), p(34.2031, 129.2875), p(32.6964, 128.8408)
        ));
        list.add(makeArea("430000", "\u718a\u672c\u770c", "Kumamoto",
            p(32.8031, 130.7078), p(32.5072, 130.6017), p(32.9369, 131.0806),
            p(32.4586, 130.1931), p(32.2109, 130.7626), p(33.0669, 130.5636)
        ));
        list.add(makeArea("440000", "\u5927\u5206\u770c", "Oita",
            p(33.2396, 131.6095), p(33.2846, 131.4910), p(33.5982, 131.1880),
            p(32.9603, 131.9001), p(32.9733, 131.3978)
        ));
        list.add(makeArea("450000", "\u5bae\u5d0e\u770c", "Miyazaki",
            p(31.9077, 131.4202), p(31.7192, 131.0612), p(32.5833, 131.6649),
            p(31.6019, 131.3788), p(32.7117, 131.3076)
        ));
        list.add(makeArea("460040", "\u5944\u7f8e\u5730\u65b9", "Amami",
            p(28.3774, 129.4938), p(27.7267, 129.0186), p(27.3900, 128.6550), p(27.0386, 128.4325)
        ));
        list.add(makeArea("460100", "\u9e7f\u5150\u5cf6\u770c\uff08\u5944\u7f8e\u5730\u65b9\u9664\u304f\uff09", "Kagoshima (Excluding Amami)",
            p(31.5966, 130.5571), p(31.8165, 130.3028), p(31.3786, 130.8523),
            p(31.2729, 130.2975), p(30.7326, 131.0014), p(30.3370, 130.5035)
        ));
        list.add(makeArea("471000", "\u6c96\u7e04\u672c\u5cf6\u5730\u65b9", "Okinawa Main Island",
            p(26.2124, 127.6809), p(26.5917, 127.9775), p(26.3344, 127.8057),
            p(26.1230, 127.6658), p(26.4244, 127.9954)
        ));
        list.add(makeArea("472000", "\u5927\u6771\u5cf6\u5730\u65b9", "Daitojima",
            p(25.8289, 131.2323), p(25.9445, 131.3036)
        ));
        list.add(makeArea("473000", "\u5bae\u53e4\u5cf6\u5730\u65b9", "Miyakojima",
            p(24.7933, 125.2811), p(24.6598, 124.7115), p(24.8344, 125.1917)
        ));
        list.add(makeArea("474000", "\u516b\u91cd\u5c71\u5730\u65b9", "Yaeyama",
            p(24.3374, 124.1570), p(24.4676, 123.0042), p(24.3490, 123.8930)
        ));

        AREAS = Collections.unmodifiableList(list);
        Map<String, Area> map = new HashMap<String, Area>(list.size() * 2);
        for (int i = 0; i < list.size(); i++) {
            Area a = list.get(i);
            map.put(a.code, a);
        }
        BY_CODE = Collections.unmodifiableMap(map);

        List<Prefecture> prefs = new ArrayList<Prefecture>(47);
        prefs.add(new Prefecture("\u5317\u6d77\u9053", "Hokkaido",
            "011000", "012000", "013000", "014030", "014100", "015000", "016000", "017000"));
        prefs.add(new Prefecture("\u9752\u68ee\u770c", "Aomori", "020000"));
        prefs.add(new Prefecture("\u5ca9\u624b\u770c", "Iwate", "030000"));
        prefs.add(new Prefecture("\u5bae\u57ce\u770c", "Miyagi", "040000"));
        prefs.add(new Prefecture("\u79cb\u7530\u770c", "Akita", "050000"));
        prefs.add(new Prefecture("\u5c71\u5f62\u770c", "Yamagata", "060000"));
        prefs.add(new Prefecture("\u798f\u5cf6\u770c", "Fukushima", "070000"));
        prefs.add(new Prefecture("\u8328\u57ce\u770c", "Ibaraki", "080000"));
        prefs.add(new Prefecture("\u6803\u6728\u770c", "Tochigi", "090000"));
        prefs.add(new Prefecture("\u7fa4\u99ac\u770c", "Gunma", "100000"));
        prefs.add(new Prefecture("\u57fc\u7389\u770c", "Saitama", "110000"));
        prefs.add(new Prefecture("\u5343\u8449\u770c", "Chiba", "120000"));
        prefs.add(new Prefecture("\u6771\u4eac\u90fd", "Tokyo", "130000"));
        prefs.add(new Prefecture("\u795e\u5948\u5ddd\u770c", "Kanagawa", "140000"));
        prefs.add(new Prefecture("\u65b0\u6f5f\u770c", "Niigata", "150000"));
        prefs.add(new Prefecture("\u5bcc\u5c71\u770c", "Toyama", "160000"));
        prefs.add(new Prefecture("\u77f3\u5ddd\u770c", "Ishikawa", "170000"));
        prefs.add(new Prefecture("\u798f\u4e95\u770c", "Fukui", "180000"));
        prefs.add(new Prefecture("\u5c71\u68a8\u770c", "Yamanashi", "190000"));
        prefs.add(new Prefecture("\u9577\u91ce\u770c", "Nagano", "200000"));
        prefs.add(new Prefecture("\u5c90\u961c\u770c", "Gifu", "210000"));
        prefs.add(new Prefecture("\u9759\u5ca1\u770c", "Shizuoka", "220000"));
        prefs.add(new Prefecture("\u611b\u77e5\u770c", "Aichi", "230000"));
        prefs.add(new Prefecture("\u4e09\u91cd\u770c", "Mie", "240000"));
        prefs.add(new Prefecture("\u6ecb\u8cc0\u770c", "Shiga", "250000"));
        prefs.add(new Prefecture("\u4eac\u90fd\u5e9c", "Kyoto", "260000"));
        prefs.add(new Prefecture("\u5927\u962a\u5e9c", "Osaka", "270000"));
        prefs.add(new Prefecture("\u5175\u5eab\u770c", "Hyogo", "280000"));
        prefs.add(new Prefecture("\u5948\u826f\u770c", "Nara", "290000"));
        prefs.add(new Prefecture("\u548c\u6b4c\u5c71\u770c", "Wakayama", "300000"));
        prefs.add(new Prefecture("\u9ce5\u53d6\u770c", "Tottori", "310000"));
        prefs.add(new Prefecture("\u5cf6\u6839\u770c", "Shimane", "320000"));
        prefs.add(new Prefecture("\u5ca1\u5c71\u770c", "Okayama", "330000"));
        prefs.add(new Prefecture("\u5e83\u5cf6\u770c", "Hiroshima", "340000"));
        prefs.add(new Prefecture("\u5c71\u53e3\u770c", "Yamaguchi", "350000"));
        prefs.add(new Prefecture("\u5fb3\u5cf6\u770c", "Tokushima", "360000"));
        prefs.add(new Prefecture("\u9999\u5ddd\u770c", "Kagawa", "370000"));
        prefs.add(new Prefecture("\u611b\u5a9b\u770c", "Ehime", "380000"));
        prefs.add(new Prefecture("\u9ad8\u77e5\u770c", "Kochi", "390000"));
        prefs.add(new Prefecture("\u798f\u5ca1\u770c", "Fukuoka", "400000"));
        prefs.add(new Prefecture("\u4f50\u8cc0\u770c", "Saga", "410000"));
        prefs.add(new Prefecture("\u9577\u5d0e\u770c", "Nagasaki", "420000"));
        prefs.add(new Prefecture("\u718a\u672c\u770c", "Kumamoto", "430000"));
        prefs.add(new Prefecture("\u5927\u5206\u770c", "Oita", "440000"));
        prefs.add(new Prefecture("\u5bae\u5d0e\u770c", "Miyazaki", "450000"));
        prefs.add(new Prefecture("\u9e7f\u5150\u5cf6\u770c", "Kagoshima", "460100", "460040"));
        prefs.add(new Prefecture("\u6c96\u7e04\u770c", "Okinawa", "471000", "472000", "473000", "474000"));
        PREFECTURES = Collections.unmodifiableList(prefs);
    }

    private JmaAreas() {}

    /** All 58 JMA forecast offices. */
    public static List<Area> offices() {
        return AREAS;
    }

    public static Area area(String code) {
        return code == null ? null : BY_CODE.get(code);
    }

    public static String label(String code, String language) {
        Area a = area(code);
        return a == null ? null : a.label(language);
    }

    public static Area nearest(double lat, double lon) {
        return nearest(lat, lon, AREAS);
    }

    /** Great-circle distance to the closest forecast-office anchor, in kilometres. */
    public static double nearestDistanceKm(double lat, double lon) {
        return nearestKm(lat, lon, AREAS).km;
    }

    public static Area nearest(double lat, double lon, Collection<Area> among) {
        return nearestKm(lat, lon, among).area;
    }

    private static boolean isFinite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    private static boolean isBlank(String s) {
        return s == null || (s.trim().length() == 0);
    }

    private static String removeSuffix(String s, String suffix) {
        return s.endsWith(suffix) ? s.substring(0, s.length() - suffix.length()) : s;
    }

    private static NearestResult nearestKm(double lat, double lon, Collection<Area> among) {
        if (!isFinite(lat) || !isFinite(lon)) return new NearestResult(null, Double.MAX_VALUE);
        if (among == null || among.isEmpty()) return new NearestResult(null, Double.MAX_VALUE);
        // A point within OFFICE_KM of an office's own city belongs to that office,
        // even when an anchor across a bay or strait sits marginally closer.
        Area priority = null;
        double priorityKm = OFFICE_KM;
        for (Area area : among) {
            double km = distanceKm(lat, lon, area.anchors.get(0));
            if (km <= priorityKm) {
                priorityKm = km;
                priority = area;
            }
        }
        if (priority != null) return new NearestResult(priority, priorityKm);
        Area best = null;
        double bestKm = Double.MAX_VALUE;
        for (Area area : among) {
            List<Anchor> anchors = area.anchors;
            for (int i = 0; i < anchors.size(); i++) {
                double km = distanceKm(lat, lon, anchors.get(i));
                if (km < bestKm) {
                    bestKm = km;
                    best = area;
                }
            }
        }
        return new NearestResult(best, bestKm);
    }

    private static List<String> prefectureOf(String text) {
        if (isBlank(text)) return null;
        String compact = text.trim().toLowerCase(Compat.ROOT).replace(" ", "").replace("\u3000", "");
        String jp;
        if (compact.endsWith("\u90fd") || compact.endsWith("\u5e9c") || compact.endsWith("\u770c")) {
            jp = compact.substring(0, compact.length() - 1);
        } else {
            jp = compact;
        }
        String en = removeSuffix(removeSuffix(removeSuffix(compact, "metropolis"), "prefecture"), "province");
        for (int i = 0; i < PREFECTURES.size(); i++) {
            Prefecture pref = PREFECTURES.get(i);
            String code;
            if (pref.ja.endsWith("\u90fd") || pref.ja.endsWith("\u5e9c") || pref.ja.endsWith("\u770c")) {
                code = pref.ja.substring(0, pref.ja.length() - 1);
            } else {
                code = pref.ja;
            }
            String english = pref.en.toLowerCase(Compat.ROOT).replace(" ", "");
            if (jp.equals(code) || en.equals(english)) {
                return pref.offices;
            }
        }
        return null;
    }

    /**
     * Resolves a device location to a JMA forecast office.
     * Returns null when the Geocoder reports a non-Japanese country, or when
     * no prefecture was recognised and the point is too far from Japan.
     */
    public static Area resolve(double lat, double lon, Reverse reverse) {
        if (!isFinite(lat) || !isFinite(lon) || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return null;
        }
        if (reverse != null && !isBlank(reverse.countryCode) && !"JP".equalsIgnoreCase(reverse.countryCode)) {
            return null;
        }
        List<Area> pool = null;
        if (reverse != null) {
            String[] fields = new String[]{reverse.adminArea, reverse.subAdminArea, reverse.locality};
            List<String> codes = null;
            for (int i = 0; i < fields.length; i++) {
                codes = prefectureOf(fields[i]);
                if (codes != null) break;
            }
            if (codes != null) {
                List<Area> matched = new ArrayList<Area>(codes.size());
                for (int i = 0; i < codes.size(); i++) {
                    Area a = BY_CODE.get(codes.get(i));
                    if (a != null) matched.add(a);
                }
                if (!matched.isEmpty()) pool = matched;
            }
        }
        NearestResult res = nearestKm(lat, lon, pool != null ? pool : AREAS);
        if (res.area == null) return null;
        if (pool == null && res.km > MAX_KM) return null;
        return res.area;
    }

    private static double distanceKm(double lat, double lon, Anchor point) {
        double dLat = Math.toRadians(point.lat - lat);
        double dLon = Math.toRadians(point.lon - lon);
        double sinLat = Math.sin(dLat / 2.0);
        double sinLon = Math.sin(dLon / 2.0);
        double a = sinLat * sinLat
            + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(point.lat)) * sinLon * sinLon;
        if (a < 0.0) a = 0.0;
        else if (a > 1.0) a = 1.0;
        return 2.0 * 6371.0 * Math.asin(Math.sqrt(a));
    }
}
