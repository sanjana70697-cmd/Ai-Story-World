package com.example.data

import com.example.R
import com.example.model.Story
import com.example.model.StoryCategory
import com.example.model.StoryLanguage
import com.example.model.StoryMood
import com.example.model.StoryScene

object SampleStoryRepository {

    fun getInitialStories(): List<Story> = listOf(
        Story(
            id = "story_obsidian_citadel",
            title = "The Lantern of Obsidian Spire",
            subtitle = "Featured Original",
            description = "Above a sea of silver mist, a lone archivist carries the last living flame into a library that remembers futures yet unwritten.",
            category = StoryCategory.FANTASY_ADVENTURE,
            mood = StoryMood.CINEMATIC,
            language = StoryLanguage.ENGLISH,
            narrator = "Julian Mercer",
            durationMinutes = 14,
            coverRes = R.drawable.img_hero_featured,
            isFeatured = true,
            isTrending = true,
            listeningProgress = 0.42f,
            lastSceneIndex = 1,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "The Mist Ascent",
                    durationSeconds = 210,
                    narrativeText = "The brass lantern swung gently against Seraphina's cloak as the obsidian stairs spiraled out of the canyon fog. Every stone beneath her boots hummed with faint golden resonance, as though the mountain itself were recalling an ancient melody."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Hall of Unwritten Ink",
                    durationSeconds = 260,
                    narrativeText = "Inside the great rotunda, shelves stretched higher than storm clouds. Thousands of glass vials hovered silently between the pillars, each holding a single spoken sentence waiting for someone brave enough to unseal the cork."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "The Seventh Astrolabe",
                    durationSeconds = 240,
                    narrativeText = "At the center of the floor lay a compass forged from starlight and dark iron. As Seraphina lowered her lantern, the rings turned of their own accord, aligning toward a coast no mortal map had ever dared to draw."
                ),
                StoryScene(
                    sceneNumber = 4,
                    title = "Dawn Over the Citadel",
                    durationSeconds = 180,
                    narrativeText = "When the golden shutters finally parted, morning poured across the valley like liquid amber. She closed the leather folio, knowing that every world begins with a single lantern raised against the dark."
                )
            )
        ),
        Story(
            id = "story_clocktower_eclipse",
            title = "Midnight at Blackwood Gate",
            subtitle = "Gothic Mystery",
            description = "When the Victorian clocktower chimes thirteen under a gilded eclipse, Detective Rowan discovers the town's missing hours.",
            category = StoryCategory.HORROR_MYSTERY,
            mood = StoryMood.SUSPENSEFUL,
            language = StoryLanguage.ENGLISH,
            narrator = "Claire Beaumont",
            durationMinutes = 11,
            coverRes = R.drawable.img_cover_horror,
            isTrending = true,
            listeningProgress = 0.68f,
            lastSceneIndex = 1,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "The Thirteenth Chime",
                    durationSeconds = 190,
                    narrativeText = "Fog curled around the iron spikes of Blackwood Gate like cold silk. Rowan checked his pocket watch; the hands stood frozen at eleven fifty-nine, yet the tower bell overhead struck a thirteenth, impossible note."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Footprints in Amber Light",
                    durationSeconds = 230,
                    narrativeText = "Beneath the single gas lamp on Ravenhurst Lane, wet cobblestones reflected two shadows where only one traveler stood. Somewhere behind the shuttered apothecary, a typewriter tapped out Rowan's own name."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "The Watchmaker's Ledger",
                    durationSeconds = 240,
                    narrativeText = "On the oak desk lay a velvet ledger bound in tarnished brass. Every citizen's borrowed minute was accounted for, signed in gold ink that shimmered brighter whenever the eclipse narrowed overhead."
                )
            )
        ),
        Story(
            id = "story_starlight_compass",
            title = "Cartographer of Lost Seas",
            subtitle = "Epic Expedition",
            description = "Armed with a fractured celestial astrolabe, Captain Kael sails beyond the edge of charted horizons to reunite twin kingdoms.",
            category = StoryCategory.FANTASY_ADVENTURE,
            mood = StoryMood.CINEMATIC,
            language = StoryLanguage.ENGLISH,
            narrator = "Marcus Sterling",
            durationMinutes = 12,
            coverRes = R.drawable.img_cover_fantasy,
            isTrending = true,
            listeningProgress = 0.25f,
            lastSceneIndex = 0,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "The Brass Needle",
                    durationSeconds = 200,
                    narrativeText = "On the volcanic ridge above Port Aurelia, Kael set the astrolabe upon dark stone. Its needle ignored the northern star completely, trembling instead toward the faint golden ribbon drifting across the southern sky."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Sails Through the Aurora",
                    durationSeconds = 250,
                    narrativeText = "By nightfall the caravel glided through mirror-still waters lit from below by luminous reefs. Even the quietest deckhand leaned over the bow rail as distant islands rose like sleeping giants."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "Harbor of Twin Crowns",
                    durationSeconds = 270,
                    narrativeText = "Signal fires answered them from cliffs carved with ancient verses. Kael lowered the gangplank, carrying the unbroken compass home after three centuries of silence."
                )
            )
        ),
        Story(
            id = "story_velvet_balcony",
            title = "Letters from the River Seine",
            subtitle = "Intimate Drama",
            description = "Two estranged composers cross paths on a rain-washed balcony in autumn, bound by an unfinished symphony and one last evening.",
            category = StoryCategory.ROMANCE_DRAMA,
            mood = StoryMood.MELANCHOLIC,
            language = StoryLanguage.FRENCH,
            narrator = "Camille Laurent",
            durationMinutes = 9,
            coverRes = R.drawable.img_cover_romance,
            isTrending = true,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Rain on Wrought Iron",
                    durationSeconds = 180,
                    narrativeText = "Streetlights smeared gold across the wet slate rooftops as Camille stepped onto the balcony. In her coat pocket rested a folded sheet of music, its final four bars left blank since winter."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "The Unplayed Nocturne",
                    durationSeconds = 200,
                    narrativeText = "From the parlor window behind her drifted the soft resonance of an upright piano. Henri had remembered the opening chord—only now he played it slower, as if leaving space for an answer."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "Golden Reflections",
                    durationSeconds = 160,
                    narrativeText = "They stood side by side watching barges slip quietly down the dark river. No grand speeches were needed; the melody they finished together said everything words had guarded for years."
                )
            )
        ),
        Story(
            id = "story_lighthouse_promise",
            title = "The Keeper Who Lit the Storm",
            subtitle = "True Courage",
            description = "During the fiercest winter gale in memory, young apprentice Mira climbs 240 steps to keep hope burning for a stranded fleet.",
            category = StoryCategory.INSPIRATIONAL,
            mood = StoryMood.HEARTWARMING,
            language = StoryLanguage.ENGLISH,
            narrator = "Nadia Brooks",
            durationMinutes = 8,
            coverRes = R.drawable.img_hero_featured,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Iron Steps in the Wind",
                    durationSeconds = 170,
                    narrativeText = "Sea spray rattled the thick glass of the watchtower like gravel. Mira gripped the cold brass rail, counting each spiral flight while her lantern cast steady gold circles ahead of her boots."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "The Fresnel Heart",
                    durationSeconds = 165,
                    narrativeText = "With trembling hands she primed the great prism lens. When the amber beam finally pierced the black wall of waves, three distant ship horns answered through the thunder."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "Quiet Harbor Morning",
                    durationSeconds = 145,
                    narrativeText = "By sunrise, every vessel sat safely moored along the stone pier. Mira leaned against the parapet, realizing greatness rarely announces itself—it simply refuses to let the light go out."
                )
            )
        ),
        Story(
            id = "story_teahouse_alibi",
            title = "The Butler's Misplaced Monocle",
            subtitle = "Witty Caper",
            description = "A charmingly disorganized manor butler tries to host a royal gala while accidentally swapping three secret envelopes.",
            category = StoryCategory.COMEDY,
            mood = StoryMood.LIGHTHEARTED,
            language = StoryLanguage.ENGLISH,
            narrator = "Arthur Pendelton",
            durationMinutes = 7,
            coverRes = R.drawable.img_cover_romance,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Three Identical Envelopes",
                    durationSeconds = 140,
                    narrativeText = "Barnaby prided himself on precision—except on Tuesdays, and especially never before coffee. Unfortunately, the Duke's soup recipe, the ambassador's speech, and the cat's vet bill all shared the same wax seal."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Applause for the Salmon",
                    durationSeconds = 150,
                    narrativeText = "When the ambassador solemnly announced that the treaty required 'a pinch of dill and thirty minutes at medium heat,' the ballroom erupted into delighted confusion."
                ),
                StoryScene(
                    sceneNumber = 3,
                    title = "The Grand Recovery",
                    durationSeconds = 130,
                    narrativeText = "By dessert, both nations had agreed the poached salmon clause was historic progress. Barnaby bowed gracefully, quietly pocketing his monocle from the punch bowl."
                )
            )
        ),
        Story(
            id = "story_whispering_clock",
            title = "Shadows Beneath the Gallery",
            subtitle = "Mystery Anthology",
            description = "A midnight restorer uncovers a hidden signature painted beneath layers of obsidian varnish in an old royal portrait.",
            category = StoryCategory.HORROR_MYSTERY,
            mood = StoryMood.SUSPENSEFUL,
            language = StoryLanguage.ENGLISH,
            narrator = "Claire Beaumont",
            durationMinutes = 10,
            coverRes = R.drawable.img_cover_horror,
            isCreatedByUser = true,
            mainCharacter = "Vera Thorne",
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Varnish and UV Light",
                    durationSeconds = 200,
                    narrativeText = "At two in the morning, the museum wing smelled of turpentine and cedar. As Vera swept her amber lamp across the canvas, a second pair of eyes emerged calmly beneath the nobleman's lapel."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "The Vault Door",
                    durationSeconds = 210,
                    narrativeText = "Behind the velvet curtain, the cipher matched the exact brushstrokes hidden on the frame. Someone had wanted this secret kept—until tonight."
                )
            )
        ),
        Story(
            id = "story_golden_steppe",
            title = "Footsteps Across the Dawn",
            subtitle = "Personal Odyssey",
            description = "A retired violinist crosses three mountain villages teaching children to build instruments from salvaged cedar and copper wire.",
            category = StoryCategory.INSPIRATIONAL,
            mood = StoryMood.HEARTWARMING,
            language = StoryLanguage.HINDI,
            narrator = "Aarav Mehta",
            durationMinutes = 9,
            coverRes = R.drawable.img_cover_fantasy,
            isCreatedByUser = true,
            mainCharacter = "Kabir Sen",
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Cedar in the Courtyard",
                    durationSeconds = 180,
                    narrativeText = "Kabir opened his weathered travel case under the banyan tree. Around him, six curious children leaned closer as raw wood slowly took the curve of a singing bow."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "First Resonance",
                    durationSeconds = 190,
                    narrativeText = "When the youngest student drew horsehair across the string for the first time, the courtyard fell wonderfully silent—listening to a future finding its voice."
                )
            )
        ),
        Story(
            id = "story_cafe_de_lune",
            title = "Two Tickets for Midnight Express",
            subtitle = "Romantic Comedy",
            description = "Two stubborn strangers end up sharing the last sleeper cabin on a luxury alpine train—and one overly dramatic dachshund.",
            category = StoryCategory.COMEDY,
            mood = StoryMood.WHIMSICAL,
            language = StoryLanguage.SPANISH,
            narrator = "Mateo Silva",
            durationMinutes = 8,
            coverRes = R.drawable.img_cover_romance,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Carriage Seven Mix-Up",
                    durationSeconds = 160,
                    narrativeText = "Both tickets clearly read Berth 4B, though only one passenger had brought a velvet hatbox and a dog wearing a cashmere scarf."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Snowbound Truce",
                    durationSeconds = 175,
                    narrativeText = "By the time the train stalled softly beneath pine-covered peaks, two rivals were sharing espresso and debating the best ending for a novel neither had finished."
                )
            )
        ),
        Story(
            id = "story_amber_promise",
            title = "Before the Curtain Falls",
            subtitle = "Stage Drama",
            description = "On closing night at the Grand Lyric Theatre, a lifelong understudy steps beneath the spotlight for the role she memorized twenty years ago.",
            category = StoryCategory.ROMANCE_DRAMA,
            mood = StoryMood.CINEMATIC,
            language = StoryLanguage.ENGLISH,
            narrator = "Evelyn Hart",
            durationMinutes = 10,
            coverRes = R.drawable.img_hero_featured,
            scenes = listOf(
                StoryScene(
                    sceneNumber = 1,
                    title = "Velvet Wings",
                    durationSeconds = 195,
                    narrativeText = "Dust motes drifted lazily through the amber stage beam as Evelyn adjusted her cuffs. Twenty seasons in the wings had taught her every breath of the score."
                ),
                StoryScene(
                    sceneNumber = 2,
                    title = "Standing Ovation",
                    durationSeconds = 210,
                    narrativeText = "When the final note hung trembling in the gilded hall, the silence lasted three heartbeats before breaking into thunder."
                )
            )
        )
    )
}
