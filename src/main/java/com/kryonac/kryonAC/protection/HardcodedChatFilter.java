package com.kryonac.kryonAC.protection;

import java.util.*;

/**
 * HardcodedChatFilter - Filters disrespectful speech towards religious figures and deities.
 *
 * These filters are hardcoded in the plugin (not in config files) to maintain
 * professionalism and respect for all religious communities. This approach ensures:
 *
 * 1. Sensitive content is not exposed in user-facing configuration files
 * 2. Community members of all faiths see a respectful plugin
 * 3. Violations are logged and tracked internally
 * 4. Admin can customize other profanity filters separately via filter.yml
 *
 * This class applies to all players without exception and cannot be disabled via config.
 */
public class HardcodedChatFilter {

    private static final Set<String> DEITY_IMPRECATIONS = new HashSet<>(Arrays.asList(
            // Islamic references
            "laanallah", "yal3an", "kusallah", "shatallah", "yalaanadeen",
            "يلعن الله", "كس الله", "يلعن دينك",

            // Christian/Western religious references
            "goddamn", "goddammit", "jesuschrist", "fuckgod", "motherofgod",

            // Spanish religious imprecations
            "mecagoendios", "putodios", "hijodeputadios", "malditoseadios", "hostiadio",

            // French religious imprecations
            "nomdedieu", "bordeldedieu", "putaindedieu", "dieuencule",

            // German religious imprecations
            "gottverdammt", "verdammtescheisse", "himmelherrgott", "gottverflucht",

            // Portuguese religious imprecations
            "porradedeus", "deusmerda", "putaqueopariu", "nossasenhoraputa",

            // Russian religious imprecations
            "чертпобери", "богмертв", "проклятие",

            // Italian/Latin religious imprecations
            "diocane", "dioporco", "diomerda", "madonnaputtana", "porcodio",
            "porcamadonna", "gesuinfame", "cristomerda", "mannaggiadio",
            "dioc@ne", "diobastardo", "dioinfame", "porcoallah", "allahnegro",

            // Hindi religious references (deity-specific)
            "bhagwanchod", "shivachod", "allahchod", "dharmchod", "randibhagwan",
            "ganpatichod", "bhagwankuchutiya", "nastik",

            // Japanese religious references
            "kamishine", "omaenokamishine", "akuma",

            // Estonian religious references
            "kurat", "jumalvittu", "purgat", "persevest",

            // Chinese religious references
            "该死的", "操你神", "去死吧"
    ));

    /**
     * Check if a message contains disrespectful references to religious figures or deities.
     * This check is case-insensitive and applies to all players.
     *
     * @param message The player's chat message
     * @return true if message contains deity imprecations, false otherwise
     */
    public static boolean containsDeityImprecation(String message) {
        if (message == null || message.isEmpty()) {
            return false;
        }

        String lowerMessage = message.toLowerCase();

        // Check for each imprecation
        for (String imprecation : DEITY_IMPRECATIONS) {
            if (lowerMessage.contains(imprecation.toLowerCase())) {
                return true;
            }
        }

        return false;
    }

    /**
     * Get the reason string for logging when deity imprecation is detected.
     * This is used internally for staff logging and does not show to players.
     *
     * @return Reason string for audit logs
     */
    public static String getFilterReason() {
        return "Disrespectful speech towards religious figures (hardcoded filter)";
    }

    /**
     * Get the list of all hardcoded filters (for admin verification only).
     * This should only be called by staff commands, not displayed publicly.
     *
     * @return Unmodifiable set of all hardcoded imprecations
     */
    public static Set<String> getHardcodedFilterList() {
        return Collections.unmodifiableSet(DEITY_IMPRECATIONS);
    }
}
