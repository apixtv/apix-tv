package com.apix.app.ui.Home.Movies.data

/**
 * «أعظم المنتجين»: film makers and series creators, Christopher Nolan first.
 *
 * The person is found on TMDB by [searchName] (id + photo, cached). Films come from TMDB's
 * crew credits (everything the person directed, wrote or produced) ordered by box office,
 * series from the titles below — TMDB's discover API cannot list series by person — ordered
 * by audience votes. A creator with no series shows films only.
 */
data class ApixCreator(
    val slug: String,
    val name: String,
    val searchName: String,
    /** Series the person created or produced: title to first-air year. */
    val series: List<Pair<String, String>> = emptyList(),
)

object ApixCreators {
    const val LIST_KEY = "creators"

    val all = listOf(
        ApixCreator("christopher-nolan", "كريستوفر نولان", "Christopher Nolan"),
        ApixCreator("steven-spielberg", "ستيفن سبيلبرغ", "Steven Spielberg", listOf(
            "Band of Brothers" to "2001", "The Pacific" to "2010", "Masters of the Air" to "2024",
            "Taken" to "2002", "Falling Skies" to "2011", "Under the Dome" to "2013", "Terra Nova" to "2011")),
        ApixCreator("james-cameron", "جيمس كاميرون", "James Cameron", listOf("Dark Angel" to "2000")),
        ApixCreator("martin-scorsese", "مارتن سكورسيزي", "Martin Scorsese", listOf(
            "Boardwalk Empire" to "2010", "Vinyl" to "2016", "Pretend It's a City" to "2021")),
        ApixCreator("quentin-tarantino", "كوينتن تارانتينو", "Quentin Tarantino"),
        ApixCreator("denis-villeneuve", "دوني فيلنوف", "Denis Villeneuve"),
        ApixCreator("ridley-scott", "ريدلي سكوت", "Ridley Scott", listOf(
            "The Good Wife" to "2009", "Numb3rs" to "2005", "The Terror" to "2018", "Raised by Wolves" to "2020")),
        ApixCreator("david-fincher", "ديفيد فينشر", "David Fincher", listOf(
            "House of Cards" to "2013", "Mindhunter" to "2017", "Love, Death & Robots" to "2019")),
        ApixCreator("peter-jackson", "بيتر جاكسون", "Peter Jackson", listOf("The Beatles: Get Back" to "2021")),
        ApixCreator("kevin-feige", "كيفن فايغي", "Kevin Feige", listOf(
            "WandaVision" to "2021", "Loki" to "2021", "The Falcon and the Winter Soldier" to "2021",
            "Hawkeye" to "2021", "Moon Knight" to "2022", "Agatha All Along" to "2024")),
        ApixCreator("jerry-bruckheimer", "جيري بروكهايمر", "Jerry Bruckheimer", listOf(
            "CSI: Crime Scene Investigation" to "2000", "Without a Trace" to "2002", "Cold Case" to "2003",
            "Lucifer" to "2016", "CSI: Miami" to "2002")),
        ApixCreator("jj-abrams", "جي جي أبرامز", "J.J. Abrams", listOf(
            "Lost" to "2004", "Alias" to "2001", "Fringe" to "2008", "Person of Interest" to "2011", "Westworld" to "2016")),
        ApixCreator("jonathan-nolan", "جوناثان نولان", "Jonathan Nolan", listOf(
            "Westworld" to "2016", "Person of Interest" to "2011", "Fallout" to "2024")),
        ApixCreator("vince-gilligan", "فينس غيليغان", "Vince Gilligan", listOf(
            "Breaking Bad" to "2008", "Better Call Saul" to "2015", "The X-Files" to "1993", "Pluribus" to "2025")),
        ApixCreator("taylor-sheridan", "تايلور شيريدان", "Taylor Sheridan", listOf(
            "Yellowstone" to "2018", "1883" to "2021", "1923" to "2022", "Tulsa King" to "2022",
            "Mayor of Kingstown" to "2021", "Landman" to "2024", "Lioness" to "2023")),
        ApixCreator("guillermo-del-toro", "غييرمو ديل تورو", "Guillermo del Toro", listOf(
            "The Strain" to "2014", "Trollhunters: Tales of Arcadia" to "2016",
            "Guillermo del Toro's Cabinet of Curiosities" to "2022")),
        ApixCreator("stanley-kubrick", "ستانلي كوبريك", "Stanley Kubrick"),
        ApixCreator("francis-ford-coppola", "فرانسيس فورد كوبولا", "Francis Ford Coppola"),
    )

    fun bySlug(slug: String): ApixCreator? = all.firstOrNull { it.slug == slug }
    fun itemId(creator: ApixCreator) = "creator:${creator.slug}"
    fun browseKey(slug: String, kind: ApixKind) = "creator:$slug:${kind.name}"
}
