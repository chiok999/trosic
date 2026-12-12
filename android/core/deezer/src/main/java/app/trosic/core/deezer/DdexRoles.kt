package app.trosic.core.deezer

/**
 * DDEX's `ContributorRole` allowed values, and the words they stand for.
 *
 * Copied verbatim from Sonora's `crates/deezer/src/ddex.rs` (`ROLES`), which takes them from
 * allowed-value-sets version 012. Deezer keys its `SNG_CONTRIBUTORS` object by these codes in
 * lowercase - `masteringsecondengineer`, `aandrmanager` - so this table is what turns a key
 * back into something a person can read.
 *
 * Generated from the reference rather than retyped: a 321-entry list is exactly the kind of
 * thing a hand copy loses an entry from, and the loss would be silent (that role would fall
 * through to the "split on underscores" path and read as one run-together word).
 */
object DdexRoles {

    /** Every DDEX contributor role, in the standard's own camel-case spelling. */
    val ALL: List<String> = listOf(
        "Adapter", "Architect", "Arranger", "Author",
        "AuthorInQuotations", "AuthorOfAfterword", "Compiler", "Composer",
        "ComposerLyricist", "Conceptor", "Creator", "DialogueAuthor",
        "Dissertant", "Engraver", "Etcher", "Journalist",
        "LandscapeArchitect", "Librettist", "Lithographer", "Lyricist",
        "MetalEngraver", "NonLyricAuthor", "PlateMaker", "Playwright",
        "Reporter", "Reviewer", "Rubricator", "ScreenplayAuthor",
        "Sculptor", "SubArranger", "SubLyricist", "Translator",
        "Woodcutter", "WoodEngraver", "WriterOfAccompanyingMaterial", "BookPublisher",
        "CopyrightClaimant", "CopyrightHolder", "MusicPublisher", "NewspaperPublisher",
        "OriginalPublisher", "PeriodicalPublisher", "SubPublisher", "SubstitutedPublisher",
        "A+R", "A+RAdministrator", "A+RCoordinator", "Accompanyist",
        "Actor", "AdditionalEngineer", "AdditionalMixingEngineer", "AdditionalPerformer",
        "AdditionalProgrammingEngineer", "AdditionalStudioProducer", "AnchorPerson", "AnimalTrainer",
        "Animator", "Annotator", "Announcer", "AAndRAdministrator",
        "AAndRCoordinator", "Armourer", "ArtCopyist", "ArtDirector",
        "Artist", "ArtistBackgroundVocalEngineer", "ArtistManager", "ArtistVocalEngineer",
        "ArtistVocalSecondEngineer", "AssistantCameraOperator", "AssistantChiefLightingTechnician", "AssistantConductor",
        "AssistantDirector", "AssistantEditor", "AssistantEngineer", "AssistantProducer",
        "AssistantVisualEditor", "AssociatedPerformer", "AssociateProducer", "AuralTrainer",
        "BackgroundVocalist", "BalanceEngineer", "BandLeader", "Binder",
        "BindingDesigner", "BookDesigner", "BookjackDesigner", "BookplateDesigner",
        "BookProducer", "BroadcastAssistant", "BroadcastJournalist", "Calligrapher",
        "CameraOperator", "Cantor", "Carpenter", "Cartographer",
        "Cartoonist", "CastingDirector", "Causeur", "Censor",
        "ChamberEnsemble", "ChamberOrchestra", "ChiefLightingTechnician", "Choir",
        "ChoirMember", "Choreographer", "Chorus", "ChorusMaster",
        "ChorusMember", "CircusArtist", "ClapperLoader", "ClubDJ",
        "CoDirector", "CoExecutiveProducer", "ColorSeparator", "Comedian",
        "CoMixer", "CoMixingEngineer", "Commentator", "CommissioningBroadcaster",
        "CompilationProducer", "ComputerGraphicCreator", "ComputerProgrammer", "ConcertMaster",
        "Conductor", "Consultant", "ContinuityChecker", "Contractor",
        "CoProducer", "Correspondent", "CostumeDesigner", "CoverDesigner",
        "Dancer", "Delineator", "Designer", "DialogueCoach",
        "DialogueDirector", "DigitalAudioWorkstationEngineer", "DigitalEditingEngineer", "DigitalEditingSecondEngineer",
        "Director", "DirectStreamDigitalEngineer", "DistributionCompany", "DJ",
        "Draughtsman", "Dresser", "Dubber", "Editor",
        "EditorInChief", "EditorOfTheDay", "Encoder", "Engineer",
        "Ensemble", "ExecutiveProducer", "Expert", "Facsimilist",
        "FightDirector", "FilmDirector", "FilmDistributor", "FilmEditor",
        "FilmProducer", "FilmSoundEngineer", "FloorManager", "FocusPuller",
        "FoleyArtist", "FoleyEditor", "FoleyMixer", "GraphicArtist",
        "GraphicAssistant", "GraphicDesigner", "Greensman", "Grip",
        "GuestConductor", "GroupMember", "Hairdresser", "HornArranger",
        "Illustrator", "ImmersiveMasteringEngineer", "ImmersiveMixingEngineer", "InitialProducer",
        "InterviewedGuest", "Interviewer", "KeyCharacter", "KeyGrip",
        "KeyTalent", "Leadman", "LeadPerformer", "LeadVocalist",
        "LightingDirector", "LightingTechnician", "LocationManager", "MakeUpArtist",
        "Manufacturer", "MasteringEngineer", "MasteringSecondEngineer", "MatteArtist",
        "Mime", "Mixer", "MixingEngineer", "MixingSecondEngineer",
        "MusicArranger", "MusicCopyist", "MusicDirector", "MusicGroup",
        "Musician", "Narrator", "NewsProducer", "NewsReader",
        "Orchestra", "OrchestraMember", "OriginalArtist", "OverdubEngineer",
        "OverdubSecondEngineer", "Painter", "Performer", "Photographer",
        "PhotographyDirector", "PlaybackSinger", "PostProducer", "PreProduction",
        "PreProductionEngineer", "PreProductionSecondEngineer", "Presenter", "PrimaryMusician",
        "PrincipalMusicDirector", "ProductionAssistant", "ProductionCompany", "ProductionCoordinator",
        "ProductionDepartment", "ProductionManager", "ProductionSecretary", "ProjectEngineer",
        "Programmer", "ProgrammingEngineer", "ProgramProducer", "PropertyManager",
        "PublishingDirector", "Puppeteer", "Pyrotechnician", "RecordingEngineer",
        "RecordingSecondEngineer", "RecordingSupervisor", "Redactor", "ReissueProducer",
        "RemixedArtist", "Remixer", "RemixingEngineer", "RemixingSecondEngineer",
        "Repetiteur", "Researcher", "ResearchTeamHead", "ResearchTeamMember",
        "Restager", "Rigger", "RightsControllerOnProduct", "Runner",
        "ScenicOperative", "ScientificAdvisor", "ScriptSupervisor", "SecondAssistantCameraOperator",
        "SecondAssistantDirector", "SecondConductor", "SecondEngineer", "SecondUnitDirector",
        "SeriesProducer", "SetDesigner", "SetDresser", "SignLanguageInterpreter",
        "Soloist", "SoundDesigner", "SoundEditor", "SoundMixer",
        "SoundRecordist", "SoundSupervisor", "Speaker", "SpecialEffectsTechnician",
        "Sponsor", "StageAssistantEngineer", "StageDirector", "StageEngineer",
        "StoryTeller", "StringArranger", "StringEngineer", "StringProducer",
        "StringsDirector", "StudioConductor", "StudioMusician", "StudioPersonnel",
        "StudioProducer", "Stunts", "SubtitlesEditor", "SubtitlesTranslator",
        "SupportingActor", "SurroundMixingEngineer", "SurroundMixingSecondEngineer", "SymphonicOrchestra",
        "TapeOperator", "TechnicalDirector", "Tonmeister", "TrackingEngineer",
        "TrackingSecondEngineer", "TransfersAndSafetiesEngineer", "TransfersAndSafetiesSecondEngineer", "TransportationManager",
        "TypeDesigner", "VideoDirector", "Videographer", "VideoMusicalDirector",
        "VideoProducer", "VisionMixer", "VisualEditor", "VisualEffectsTechnician",
        "VocalArranger", "VocalEditingEngineer", "VocalEditingSecondEngineer", "VocalEngineer",
        "Vocalist", "VocalSecondEngineer", "VocalProducer", "VoiceActor",
        "Wardrobe",
    )

    private val BY_LOWER: Map<String, String> = ALL.associateBy { it.lowercase() }

    /**
     * The words of [key], or null when it is not a DDEX role.
     *
     * A word starts at a capital that follows a small letter, or at the last capital of an
     * acronym running into a word, so `A+RAdministrator` splits after the `R` and
     * `MasteringSecondEngineer` splits at each capital. Words after the first are lowercased,
     * except acronyms such as `DJ` and `A+R`, which are left alone.
     */
    fun words(key: String): String? {
        val code = BY_LOWER[key.lowercase()] ?: return null
        val letters = code.toCharArray()
        val spaced = StringBuilder(code.length + 4)
        for (at in letters.indices) {
            val letter = letters[at]
            val before = if (at > 0) letters[at - 1] else null
            val after = if (at + 1 < letters.size) letters[at + 1] else null
            val starts = letter.isUpperCase() && before != null &&
                (before.isLowerCase() || (before.isUpperCase() && after != null && after.isLowerCase()))
            if (starts) spaced.append(' ')
            spaced.append(letter)
        }
        return spaced.split(' ')
            .filter { it.isNotEmpty() }
            .mapIndexed { index, word ->
                // Lowercase every word after the first, but keep acronyms such as DJ and A+R.
                if (index > 0 && word.drop(1).any { it.isLowerCase() }) word.lowercase() else word
            }
            .joinToString(" ")
    }
}
