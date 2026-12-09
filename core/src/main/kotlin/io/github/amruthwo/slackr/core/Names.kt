// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlin.random.Random

/** A default name and the emoji that goes with it. */
data class DefaultName(val name: String, val emoji: String)

/**
 * Quirky, workplace-safe default names (SPEC §11): "Caffeinated Capybara ☕", "Synergy Llama 🦙".
 * The emoji comes from the adjective when it has one, else from the animal. Curated: nothing mean.
 */
object Names {
    private class Word(val text: String, val emoji: String?)
    private fun w(text: String, emoji: String? = null) = Word(text, emoji)

    private val adjectives = listOf(
        // Office life
        w("Caffeinated", "☕"), w("Spreadsheet", "📊"), w("Synergy"), w("Deadline"), w("Out-of-Office", "🏖️"),
        w("Circle-Back"), w("Bandwidth", "📶"), w("Standup", "🧍"), w("Reply-All", "📧"), w("Agile"),
        w("Async"), w("Bullet-Point"), w("Calendar", "📅"), w("Coffee-Break", "🍩"), w("Cubicle"),
        w("Dashboard", "📈"), w("Decaf"), w("Ergonomic", "🪑"), w("Espresso"), w("Fax-Machine", "📠"),
        w("Flex-Time"), w("Friday", "🎉"), w("Hybrid"), w("Inbox-Zero", "📥"), w("Keyboard", "⌨️"),
        w("Kanban"), w("Laminated"), w("Lunchtime", "🥪"), w("Markdown"), w("Mid-Quarter"),
        w("Mobile", "📱"), w("Monday"), w("Noise-Cancelling", "🎧"), w("Networking"), w("Offsite"),
        w("Onboarding"), w("Paperclip", "📎"), w("Pivot"), w("Sticky-Note", "🗒️"), w("Printer", "🖨️"),
        w("Quarterly"), w("Remote"), w("Retro"), w("Roadmap", "🗺️"), w("Scrum"),
        w("Sprint", "🏃"), w("Stapler"), w("Team-Building"), w("Thumbs-Up", "👍"), w("Timezone", "🌍"),
        w("Touch-Base"), w("Podcast", "🎙️"), w("Video-Call", "📹"), w("Whiteboard"), w("Work-From-Home", "🏠"),
        w("Brainstorm", "💡"), w("Lanyard"), w("Snack-Drawer", "🍪"), w("Watercooler", "🚰"), w("Hot-Desk"),
        // Generally cheerful
        w("Bubbly", "🫧"), w("Cheery"), w("Chill"), w("Cosmic", "🌌"), w("Curious"),
        w("Dapper", "🎩"), w("Dazzling", "✨"), w("Breezy"), w("Bouncy"), w("Brave"),
        w("Clever"), w("Crafty"), w("Dreamy", "💭"), w("Eager"), w("Fancy"),
        w("Fluffy"), w("Friendly"), w("Funky", "🕺"), w("Gentle"), w("Giggly"),
        w("Glittery"), w("Groovy"), w("Happy"), w("Hearty"), w("Humble"),
        w("Jazzy", "🎷"), w("Jolly"), w("Keen"), w("Kind"), w("Lucky", "🍀"),
        w("Majestic", "👑"), w("Mellow"), w("Merry"), w("Mighty", "💪"), w("Nifty"),
        w("Noble"), w("Peppy"), w("Perky"), w("Plucky"), w("Polite"),
        w("Punctual", "⏰"), w("Quick"), w("Quirky"), w("Radiant"), w("Well-Rested", "😴"),
        w("Rocket", "🚀"), w("Snazzy"), w("Sparkly"), w("Spicy", "🌶️"), w("Sprightly"),
        w("Steady"), w("Sunny", "☀️"), w("Swift"), w("Thrifty"), w("Tidy", "🧹"),
        w("Trusty"), w("Witty"), w("Zesty", "🍋"), w("Zippy", "⚡"), w("Zen", "🧘"),
    )

    private val animals = listOf(
        w("Capybara", "🛁"), w("Sloth", "🦥"), w("Llama", "🦙"), w("Dodo", "🦤"), w("Otter", "🦦"),
        w("Crab", "🦀"), w("Badger", "🦡"), w("Stingray", "🌊"), w("Raccoon", "🦝"), w("Okapi", "🦓"),
        w("Walrus", "🦭"), w("Ant", "🐜"), w("Bat", "🦇"), w("Bear", "🐻"), w("Beaver", "🦫"),
        w("Bee", "🐝"), w("Beetle", "🪲"), w("Bison", "🦬"), w("Butterfly", "🦋"), w("Camel", "🐫"),
        w("Cat", "🐈"), w("Chipmunk", "🐿️"), w("Cricket", "🦗"), w("Crocodile", "🐊"), w("Deer", "🦌"),
        w("Dog", "🐕"), w("Dolphin", "🐬"), w("Dove", "🕊️"), w("Dragon", "🐉"), w("Duck", "🦆"),
        w("Eagle", "🦅"), w("Elephant", "🐘"), w("Flamingo", "🦩"), w("Fox", "🦊"), w("Frog", "🐸"),
        w("Giraffe", "🦒"), w("Goat", "🐐"), w("Goose", "🪿"), w("Gorilla", "🦍"), w("Hamster", "🐹"),
        w("Hedgehog", "🦔"), w("Hippo", "🦛"), w("Horse", "🐎"), w("Jellyfish", "🪼"), w("Kangaroo", "🦘"),
        w("Koala", "🐨"), w("Ladybug", "🐞"), w("Leopard", "🐆"), w("Lion", "🦁"), w("Lizard", "🦎"),
        w("Lobster", "🦞"), w("Mammoth", "🦣"), w("Monkey", "🐒"), w("Moose", "🫎"), w("Mouse", "🐁"),
        w("Octopus", "🐙"), w("Orangutan", "🦧"), w("Owl", "🦉"), w("Ox", "🐂"), w("Panda", "🐼"),
        w("Parrot", "🦜"), w("Peacock", "🦚"), w("Penguin", "🐧"), w("Poodle", "🐩"), w("Pufferfish", "🐡"),
        w("Rabbit", "🐇"), w("Ram", "🐏"), w("Rhino", "🦏"), w("Rooster", "🐓"), w("Brontosaurus", "🦕"),
        w("Seal", "🦭"), w("Shark", "🦈"), w("Sheep", "🐑"), w("Shrimp", "🦐"), w("Snail", "🐌"),
        w("Squid", "🦑"), w("Swan", "🦢"), w("Tiger", "🐅"), w("T-Rex", "🦖"), w("Turkey", "🦃"),
        w("Turtle", "🐢"), w("Unicorn", "🦄"), w("Whale", "🐋"), w("Wolf", "🐺"), w("Zebra", "🦓"),
        w("Clownfish", "🐠"), w("Chick", "🐤"), w("Bluebird", "🐦"), w("Phoenix", "🐦‍🔥"), w("Polar Bear", "🐻‍❄️"),
        w("Water Buffalo", "🐃"), w("Caterpillar", "🐛"), w("Oyster", "🦪"), w("Narwhal", "🐳"), w("Platypus", "🦆"),
        w("Axolotl", "🦎"), w("Manatee", "🌊"), w("Alpaca", "🦙"), w("Meerkat", "🐾"), w("Lemur", "🐒"),
        w("Wombat", "🐾"), w("Quokka", "😊"), w("Pangolin", "🦔"), w("Puffin", "🐧"), w("Toucan", "🦜"),
        w("Pelican", "🐦"), w("Heron", "🐦"), w("Gecko", "🦎"), w("Iguana", "🦎"), w("Newt", "🦎"),
        w("Marmot", "🐿️"), w("Yak", "🐂"), w("Gazelle", "🦌"), w("Moth", "🦋"), w("Tortoise", "🐢"),
        w("Mongoose", "🐾"), w("Armadillo", "🐾"), w("Koi", "🎏"), w("Goldfish", "🐟"), w("Seahorse", "🌊"),
        w("Starfish", "⭐"), w("Hermit Crab", "🐚"), w("Red Panda", "🐼"), w("Snow Leopard", "🐆"), w("Hummingbird", "🐦"),
    )

    val adjectiveCount get() = adjectives.size
    val animalCount get() = animals.size

    /** Every name this list can make, for tests. */
    internal fun all(): Sequence<DefaultName> =
        adjectives.asSequence().flatMap { a -> animals.asSequence().map { make(a, it) } }

    fun random(random: Random = Random.Default): DefaultName = make(adjectives.random(random), animals.random(random))

    /** A stable default name for a node, so a brand-new install has the same name each launch. */
    fun forNode(nodeId: String): DefaultName = random(Random(nodeId.hashCode()))

    private fun make(adjective: Word, animal: Word) =
        DefaultName("${adjective.text} ${animal.text}", adjective.emoji ?: animal.emoji ?: "🙂")

    /** Emoji choices for the profile picker: everything the names use, in list order, no repeats. */
    val emojiChoices: List<String> by lazy {
        (adjectives.mapNotNull { it.emoji } + animals.mapNotNull { it.emoji } + listOf("🙂", "😎", "🤓", "🥳", "🤖", "👾", "🌈", "🍕", "🎧", "🎬", "🍿", "🎮"))
            .distinct()
    }

    /** "Synergy Llama" → "Synergy Llama 2" (then 3, …) if someone in the mesh already has the name. */
    fun uniqueIn(name: String, taken: Collection<String>): String {
        val lower = taken.mapTo(HashSet()) { it.lowercase() }
        if (name.lowercase() !in lower) return name
        var n = 2
        while ("$name $n".lowercase() in lower) n++
        return "$name $n"
    }
}
