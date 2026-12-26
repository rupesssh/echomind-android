package com.echomind.core.data.content

import com.echomind.core.model.CategoryTemplate
import com.echomind.core.model.CharacterProfile
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.QuickCallItem
import com.echomind.core.model.RelationalPuzzle
import com.echomind.core.model.SpatialAnchor
import com.echomind.core.model.StoryTemplate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 100% offline English content bank covering everyday words, realistic stories,
 * verbal fluency categories, processing-speed prompts, relational puzzles, and science-backed tips.
 */
@Singleton
class OfflineContentBank @Inject constructor() : ContentProvider {

    private val tier1Words = listOf(
        "apple", "river", "table", "chair", "clock", "bridge", "garden", "window",
        "bottle", "market", "pencil", "mirror", "kettle", "pillow", "candle", "basket",
        "ticket", "guitar", "forest", "harbor", "silver", "butter", "camera", "ladder",
        "planet", "jacket", "letter", "carpet", "hammer", "island"
    )

    private val tier2Words = listOf(
        "compass", "lantern", "notebook", "umbrella", "bicycle", "calendar", "envelope",
        "blanket", "highway", "feather", "stadium", "workshop", "meadow", "anchor",
        "curtain", "diamond", "horizon", "balcony", "orchard", "station", "journey",
        "measure", "whistle", "cabinet", "glacier", "package"
    )

    private val tier3Words = listOf(
        "telescope", "labyrinth", "orchestra", "foundation", "blueprint", "milestone",
        "sanctuary", "pendulum", "chronicle", "architect", "trajectory", "harmony",
        "perspective", "resonance", "equilibrium", "tapestry", "navigator", "citadel"
    )

    private val storyList = listOf(
        StoryTemplate(
            id = "s1",
            narrative = "Maya needs three blue folders before Thursday's four fifteen meeting on Oak Street.",
            question = "How many folders and what color does Maya need?",
            expectedKeywords = listOf("three", "blue"),
            expectedDisplay = "Three blue folders",
            synonyms = mapOf("three" to listOf("3")),
            followUpQuestion = "Which street is Maya's meeting on?",
            followUpAnswer = "Oak Street",
            levelMin = 1
        ),
        StoryTemplate(
            id = "s2",
            narrative = "Kiran parked on level four, section B, near the green elevator at the train station.",
            question = "Which level and section did Kiran park in?",
            expectedKeywords = listOf("four", "b"),
            expectedDisplay = "Level 4, section B",
            synonyms = mapOf("four" to listOf("4"), "b" to listOf("bee")),
            followUpQuestion = "What color was the elevator near Kiran's car?",
            followUpAnswer = "Green",
            levelMin = 1
        ),
        StoryTemplate(
            id = "s3",
            narrative = "David promised to buy fresh lemons, cinnamon, and two loaves of bread on his walk home.",
            question = "Name two items David needed to buy.",
            expectedKeywords = listOf("lemons", "bread"),
            expectedDisplay = "Lemons, cinnamon, and bread",
            synonyms = mapOf("lemons" to listOf("lemon"), "bread" to listOf("loaves", "loaf")),
            followUpQuestion = "What spice was on David's list?",
            followUpAnswer = "Cinnamon",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s4",
            narrative = "Priya's flight departs from gate twelve at six forty tomorrow morning with one carry-on bag.",
            question = "Which gate and what time does Priya's flight depart?",
            expectedKeywords = listOf("twelve", "six"),
            expectedDisplay = "Gate 12 at 6:40",
            synonyms = mapOf("twelve" to listOf("12"), "six" to listOf("6", "640", "6 40")),
            followUpQuestion = "How many bags is Priya carrying on?",
            followUpAnswer = "One",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s5",
            narrative = "Elena left her silver watch beside the ceramic mug on the kitchen counter before yoga.",
            question = "What did Elena leave on the counter, and beside what?",
            expectedKeywords = listOf("watch", "mug"),
            expectedDisplay = "Silver watch beside the mug",
            synonyms = mapOf("mug" to listOf("cup")),
            followUpQuestion = "Where was Elena heading after leaving home?",
            followUpAnswer = "Yoga",
            levelMin = 1
        ),
        StoryTemplate(
            id = "s6",
            narrative = "Tomas booked table seven under the name Rivera for Friday at seven thirty PM.",
            question = "What table number and evening did Tomas book?",
            expectedKeywords = listOf("seven", "friday"),
            expectedDisplay = "Table 7 on Friday",
            synonyms = mapOf("seven" to listOf("7")),
            followUpQuestion = "What last name is the reservation under?",
            followUpAnswer = "Rivera",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s7",
            narrative = "Nina's library book on ocean currents is due back next Tuesday, and the fine is two dollars.",
            question = "When is Nina's book due back?",
            expectedKeywords = listOf("tuesday"),
            expectedDisplay = "Next Tuesday",
            followUpQuestion = "What topic is Nina's book about?",
            followUpAnswer = "Ocean currents",
            levelMin = 1
        ),
        StoryTemplate(
            id = "s8",
            narrative = "Sam borrowed a brass lamp from his neighbor Mr. Patel in apartment nine zero two.",
            question = "Which apartment does Mr. Patel live in?",
            expectedKeywords = listOf("nine", "two"),
            expectedDisplay = "Apartment 902",
            synonyms = mapOf("nine" to listOf("9", "902"), "two" to listOf("2", "902")),
            followUpQuestion = "What object did Sam borrow?",
            followUpAnswer = "Brass lamp",
            levelMin = 3
        ),
        StoryTemplate(
            id = "s9",
            narrative = "Mei is watering the ferns on the balcony every Monday and Thursday using rainwater.",
            question = "Which two days does Mei water the ferns?",
            expectedKeywords = listOf("monday", "thursday"),
            expectedDisplay = "Monday and Thursday",
            followUpQuestion = "Where are Mei's ferns kept?",
            followUpAnswer = "Balcony",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s10",
            narrative = "Omar ordered a medium roast coffee and an almond croissant for eight dollars at Harbor Cafe.",
            question = "What pastry and price did Omar pay?",
            expectedKeywords = listOf("croissant", "eight"),
            expectedDisplay = "Almond croissant, 8 dollars",
            synonyms = mapOf("eight" to listOf("8")),
            followUpQuestion = "What was the name of the cafe?",
            followUpAnswer = "Harbor Cafe",
            levelMin = 3
        ),
        StoryTemplate(
            id = "s11",
            narrative = "Arjun scheduled his dentist checkup for Wednesday at ten thirty in room two hundred four.",
            question = "What day and room is Arjun's checkup?",
            expectedKeywords = listOf("wednesday", "four"),
            expectedDisplay = "Wednesday, room 204",
            synonyms = mapOf("four" to listOf("204")),
            followUpQuestion = "What time is Arjun's appointment?",
            followUpAnswer = "ten thirty",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s12",
            narrative = "Hannah packed two red umbrellas and a thermos of ginger tea before driving to the lake.",
            question = "What tea and how many umbrellas did Hannah pack?",
            expectedKeywords = listOf("ginger", "two"),
            expectedDisplay = "Two umbrellas and ginger tea",
            synonyms = mapOf("two" to listOf("2")),
            followUpQuestion = "What color were the umbrellas?",
            followUpAnswer = "red",
            levelMin = 1
        ),
        StoryTemplate(
            id = "s13",
            narrative = "Leo's guitar lesson starts at five fifteen every Tuesday above the corner bakery on Maple Avenue.",
            question = "What time and day is Leo's guitar lesson?",
            expectedKeywords = listOf("five", "tuesday"),
            expectedDisplay = "Tuesday at 5:15",
            synonyms = mapOf("five" to listOf("5", "515")),
            followUpQuestion = "Which street is the bakery on?",
            followUpAnswer = "Maple Avenue",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s14",
            narrative = "Ananya returned three hardcover novels and borrowed a travel guide about Iceland.",
            question = "How many novels did Ananya return and which country was the guide about?",
            expectedKeywords = listOf("three", "iceland"),
            expectedDisplay = "Three novels, Iceland guide",
            synonyms = mapOf("three" to listOf("3")),
            followUpQuestion = "What kind of book did Ananya borrow?",
            followUpAnswer = "travel guide",
            levelMin = 2
        ),
        StoryTemplate(
            id = "s15",
            narrative = "Victor measured six feet of oak trim and bought a box of brass nails for fourteen dollars.",
            question = "What wood and price did Victor pay?",
            expectedKeywords = listOf("oak", "fourteen"),
            expectedDisplay = "Oak trim, 14 dollars",
            synonyms = mapOf("fourteen" to listOf("14")),
            followUpQuestion = "What kind of nails did Victor buy?",
            followUpAnswer = "brass",
            levelMin = 3
        ),
        StoryTemplate(
            id = "s16",
            narrative = "Sofia meets Dr. Rao on the third floor beside the botanical mural at noon.",
            question = "Which floor and time does Sofia meet Dr. Rao?",
            expectedKeywords = listOf("third", "noon"),
            expectedDisplay = "Third floor at noon",
            synonyms = mapOf("third" to listOf("3"), "noon" to listOf("twelve", "12")),
            followUpQuestion = "What was the doctor's last name?",
            followUpAnswer = "Rao",
            levelMin = 3
        ),
        StoryTemplate(
            id = "s17",
            narrative = "Ben changed the passcode on the garden gate to seven four one nine before leaving town.",
            question = "What is the new garden gate passcode?",
            expectedKeywords = listOf("seven", "four", "one", "nine"),
            expectedDisplay = "7 4 1 9",
            synonyms = mapOf("seven" to listOf("7"), "four" to listOf("4"), "one" to listOf("1"), "nine" to listOf("9")),
            followUpQuestion = "Which gate got the new passcode?",
            followUpAnswer = "garden",
            levelMin = 4
        ),
        StoryTemplate(
            id = "s18",
            narrative = "Rhea picked up lavender soap, olive oil, and six green pears from the Saturday market.",
            question = "Name the fruit and soap scent Rhea bought.",
            expectedKeywords = listOf("pears", "lavender"),
            expectedDisplay = "Lavender soap and pears",
            synonyms = mapOf("pears" to listOf("pear")),
            followUpQuestion = "Which day of the week was the market?",
            followUpAnswer = "Saturday",
            levelMin = 2
        )
    )

    private val categoryList = listOf(
        CategoryTemplate(
            id = "cat_fruits",
            promptName = "fruits",
            validExamples = setOf("apple", "banana", "mango", "orange", "pear", "grape", "kiwi", "peach", "plum", "cherry", "melon", "lemon", "lime", "berry", "fig", "guava", "papaya"),
            alternatePromptName = "colors",
            alternateExamples = setOf("red", "blue", "green", "yellow", "black", "white", "purple", "pink", "brown", "grey", "gray", "orange", "gold", "silver")
        ),
        CategoryTemplate(
            id = "cat_kitchen",
            promptName = "kitchen items",
            validExamples = setOf("spoon", "fork", "knife", "plate", "bowl", "cup", "mug", "pan", "pot", "kettle", "toaster", "blender", "oven", "fridge", "glass", "jar", "whisk", "ladle", "tray"),
            alternatePromptName = "animals",
            alternateExamples = setOf("dog", "cat", "lion", "tiger", "bear", "wolf", "fox", "deer", "horse", "cow", "sheep", "goat", "bird", "fish", "frog", "whale", "zebra", "monkey", "rabbit")
        ),
        CategoryTemplate(
            id = "cat_cities",
            promptName = "cities",
            validExamples = setOf("london", "paris", "tokyo", "delhi", "mumbai", "new york", "rome", "berlin", "sydney", "toronto", "singapore", "dubai", "madrid", "lisbon", "cairo", "oslo", "seoul", "chicago", "boston"),
            alternatePromptName = "vegetables",
            alternateExamples = setOf("carrot", "potato", "onion", "tomato", "spinach", "pepper", "garlic", "celery", "broccoli", "cabbage", "bean", "pea", "corn", "beet", "radish", "squash")
        ),
        CategoryTemplate(
            id = "cat_transport",
            promptName = "vehicles",
            validExamples = setOf("car", "bus", "train", "bike", "bicycle", "scooter", "plane", "boat", "ship", "truck", "van", "taxi", "tram", "metro", "subway", "ferry", "jet", "rocket"),
            alternatePromptName = "sports",
            alternateExamples = setOf("cricket", "soccer", "football", "tennis", "golf", "hockey", "boxing", "swimming", "cycling", "running", "chess", "rugby", "baseball", "basketball", "badminton")
        ),
        CategoryTemplate(
            id = "cat_nature",
            promptName = "things found in nature",
            validExamples = setOf("tree", "river", "rock", "cloud", "leaf", "flower", "grass", "lake", "ocean", "sand", "mountain", "hill", "forest", "stream", "wind", "rain", "snow", "sun", "moon", "star"),
            alternatePromptName = "tools",
            alternateExamples = setOf("hammer", "saw", "wrench", "drill", "pliers", "screwdriver", "level", "clamp", "axe", "chisel", "ruler", "tape", "shovel", "rake")
        ),
        CategoryTemplate(
            id = "cat_music",
            promptName = "musical instruments",
            validExamples = setOf("guitar", "piano", "violin", "drums", "flute", "cello", "harp", "trumpet", "saxophone", "sitar", "tabla", "clarinet", "banjo", "ukulele", "organ"),
            alternatePromptName = "weather words",
            alternateExamples = setOf("rain", "snow", "sunny", "cloudy", "storm", "wind", "fog", "mist", "hail", "breeze", "thunder", "heat", "frost", "drizzle")
        ),
        CategoryTemplate(
            id = "cat_clothing",
            promptName = "items of clothing",
            validExamples = setOf("shirt", "pants", "jacket", "coat", "dress", "skirt", "socks", "shoes", "hat", "scarf", "gloves", "belt", "sweater", "kurta", "shawl", "shorts"),
            alternatePromptName = "body parts",
            alternateExamples = setOf("hand", "foot", "head", "arm", "leg", "ear", "eye", "nose", "mouth", "neck", "shoulder", "elbow", "knee", "wrist", "back")
        ),
        CategoryTemplate(
            id = "cat_professions",
            promptName = "jobs or professions",
            validExamples = setOf("doctor", "teacher", "nurse", "chef", "pilot", "artist", "writer", "lawyer", "driver", "farmer", "dentist", "engineer", "baker", "tailor", "singer", "actor"),
            alternatePromptName = "furniture",
            alternateExamples = setOf("chair", "table", "sofa", "bed", "desk", "shelf", "bench", "stool", "cabinet", "dresser", "couch", "wardrobe", "mirror", "lamp")
        )
    )

    private val quickCalls = listOf(
        QuickCallItem("q1", "Living or non-living?", "Tiger", "living", listOf("alive")),
        QuickCallItem("q2", "Living or non-living?", "Spoon", "non living", listOf("nonliving", "not living", "no", "object")),
        QuickCallItem("q3", "Living or non-living?", "Oak tree", "living", listOf("alive", "plant")),
        QuickCallItem("q4", "Living or non-living?", "Brick", "non living", listOf("nonliving", "not living", "no")),
        QuickCallItem("q5", "Bigger or smaller than a shoebox?", "Bicycle", "bigger", listOf("larger", "big")),
        QuickCallItem("q6", "Bigger or smaller than a shoebox?", "Coin", "smaller", listOf("tiny", "little", "small")),
        QuickCallItem("q7", "Bigger or smaller than a shoebox?", "Refrigerator", "bigger", listOf("larger", "big")),
        QuickCallItem("q8", "Bigger or smaller than a shoebox?", "Key", "smaller", listOf("small", "little")),
        QuickCallItem("q9", "Hot or cold?", "Iceberg", "cold", listOf("freezing", "chilly")),
        QuickCallItem("q10", "Hot or cold?", "Campfire", "hot", listOf("warm", "burning")),
        QuickCallItem("q11", "Odd or even?", "Seventeen", "odd", listOf("odd")),
        QuickCallItem("q12", "Odd or even?", "Twenty four", "even", listOf("even")),
        QuickCallItem("q13", "Odd or even?", "Forty two", "even", listOf("even")),
        QuickCallItem("q14", "Odd or even?", "Nine", "odd", listOf("odd")),
        QuickCallItem("q15", "Sweet or savory?", "Honey", "sweet", listOf("sweet")),
        QuickCallItem("q16", "Sweet or savory?", "Garlic", "savory", listOf("savoury", "spicy", "salty")),
        QuickCallItem("q17", "Land or water animal?", "Dolphin", "water", listOf("ocean", "sea")),
        QuickCallItem("q18", "Land or water animal?", "Camel", "land", listOf("desert", "earth")),
        QuickCallItem("q19", "Day or night?", "Midnight", "night", listOf("dark", "evening")),
        QuickCallItem("q20", "Day or night?", "Noon", "day", listOf("afternoon", "morning")),
        QuickCallItem("q21", "Metal or wood?", "Hammer head", "metal", listOf("steel", "iron")),
        QuickCallItem("q22", "Metal or wood?", "Log", "wood", listOf("timber", "tree")),
        QuickCallItem("q23", "Soft or hard?", "Pillow", "soft", listOf("fluffy")),
        QuickCallItem("q24", "Soft or hard?", "Marble", "hard", listOf("solid", "stone")),
        QuickCallItem("q25", "Indoor or outdoor?", "Lighthouse", "outdoor", listOf("outside")),
        QuickCallItem("q26", "Indoor or outdoor?", "Closet", "indoor", listOf("inside"))
    )

    private val puzzles = listOf(
        RelationalPuzzle("p1", "Maya is taller than Raj. Raj is taller than Sam.", "Who is shortest?", "Sam", 1),
        RelationalPuzzle("p2", "The red box is heavier than the blue box. The green box is heavier than the red box.", "Which box is heaviest?", "green", 1),
        RelationalPuzzle("p3", "Elena arrived before Tomas. Priya arrived before Elena.", "Who arrived first?", "Priya", 1),
        RelationalPuzzle("p4", "Hold the words: river, apple, clock. Put them in alphabetical order.", "Which word comes last?", "river", 2),
        RelationalPuzzle("p5", "Hold the numbers: eight, three, six. Put them lowest to highest.", "Which number is in the middle?", "six", 2),
        RelationalPuzzle("p6", "North is ahead of you. Turn right once, then turn right again.", "Which direction are you facing?", "south", 3),
        RelationalPuzzle("p7", "Kiran is older than Ben. Zoe is younger than Ben. Maya is older than Kiran.", "Who is youngest?", "Zoe", 3),
        RelationalPuzzle("p8", "If Tuesday was yesterday, what day is tomorrow?", "Name tomorrow.", "Thursday", 2),
        RelationalPuzzle("p9", "Hold the letters: M, D, K, A. Sort them alphabetically.", "Which letter is second?", "D", 4),
        RelationalPuzzle("p10", "Train A leaves at nine. Train B leaves forty minutes later.", "What time does Train B leave?", "nine forty", 3),
        RelationalPuzzle("p11", "The glass jar sits left of the plate. The mug sits left of the glass jar.", "Which item is farthest right?", "plate", 2),
        RelationalPuzzle("p12", "Start at ten. Add five, then subtract three.", "What number do you have?", "twelve", 2),
        RelationalPuzzle("p13", "Silver is cheaper than gold. Bronze is cheaper than silver.", "Which metal is most expensive?", "gold", 1),
        RelationalPuzzle("p14", "Hold the words: lantern, anchor, meadow. Sort them alphabetically.", "Which word is middle?", "lantern", 3),
        RelationalPuzzle("p15", "If today is Friday, what day was it three days ago?", "Name the day.", "Tuesday", 3),
        RelationalPuzzle("p16", "A meeting lasts forty five minutes and ends at three PM.", "When did it start?", "two fifteen", 4),
        RelationalPuzzle("p17", "Omar finished faster than Leo. Rhea finished faster than Omar.", "Who finished last?", "Leo", 2),
        RelationalPuzzle("p18", "Double the number seven, then subtract four.", "What is the result?", "ten", 2)
    )

    private val tips = listOf(
        "Group digits into pairs or threes — chunking effectively doubles how much your mind can hold.",
        "Speaking answers aloud activates motor and hearing pathways together, strengthening memory traces.",
        "When you hear a name or errand, attach it to one quick, vivid picture in your mind.",
        "Short breaks let your brain replay and lock in new patterns — steady daily sessions beat cramming.",
        "Try a hands-free Walk and Recall tomorrow: light movement sharply boosts verbal encoding.",
        "Before bed, spending two minutes recalling your day's key facts taps sleep-based consolidation.",
        "When middle items feel slippery, deliberately pause for a beat halfway through a list.",
        "Notice the difference between knowing and guessing — accurate confidence helps you learn faster.",
        "If an answer feels stuck, picture the context or room around it to trigger related cues."
    )

    private val anchors = listOf(
        SpatialAnchor("front door", -0.95f),
        SpatialAnchor("kitchen table", -0.48f),
        SpatialAnchor("window sill", 0.0f),
        SpatialAnchor("bookshelf", 0.48f),
        SpatialAnchor("armchair", 0.95f)
    )

    private val characters = listOf(
        CharacterProfile("ch1", "Kiran", "botanist", "Jaipur", "chess"),
        CharacterProfile("ch2", "Hannah", "architect", "Dublin", "kayaking"),
        CharacterProfile("ch3", "Tomas", "baker", "Lisbon", "gardening"),
        CharacterProfile("ch4", "Ananya", "cardiologist", "Chennai", "painting"),
        CharacterProfile("ch5", "David", "carpenter", "Toronto", "cycling"),
        CharacterProfile("ch6", "Mei", "pianist", "Singapore", "origami"),
        CharacterProfile("ch7", "Omar", "journalist", "Cairo", "hiking"),
        CharacterProfile("ch8", "Sofia", "chemist", "Madrid", "swimming"),
        CharacterProfile("ch9", "Arjun", "teacher", "Bengaluru", "photography"),
        CharacterProfile("ch10", "Elena", "pilot", "Vienna", "baking")
    )

    override fun wordsForLevel(tier: Int): List<String> = when {
        tier <= 1 -> tier1Words
        tier == 2 -> tier1Words + tier2Words
        else -> tier2Words + tier3Words
    }

    override fun stories(): List<StoryTemplate> = storyList

    override fun categories(): List<CategoryTemplate> = categoryList

    override fun quickCallItems(): List<QuickCallItem> = quickCalls

    override fun relationalPuzzles(): List<RelationalPuzzle> = puzzles

    override fun coachingTips(): List<String> = tips

    override fun palaceAnchors(): List<SpatialAnchor> = anchors

    override fun characterProfiles(): List<CharacterProfile> = characters
}
