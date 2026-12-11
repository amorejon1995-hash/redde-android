package com.onyx.app.localization

/**
 * Les libellés des **briefings** (R4) : le deck au-dessus de la liste, la feuille d'un
 * briefing, tous les briefings gardés, et Your Day — ses jobs quotidiens, leurs pages,
 * et la façon dont chacun atteint la personne.
 *
 * Les titres des jobs quotidiens et leurs libellés d'options vivent dans le modèle
 * (`DailyJob`) et se traduisent ici comme les autres libellés d'écran ; les mots d'un
 * briefing lui-même sont ceux de l'agent et ne se traduisent jamais.
 */
internal val onyxBriefingsFrench: Map<String, String> = linkedMapOf(
    // Le deck et la liste.
    "Briefings" to "Briefings",
    "Today" to "Aujourd’hui",
    "Updates" to "Nouveautés",
    "Tap to read, hold for more" to "Touchez pour lire, maintenez pour plus",
    "All Briefings" to "Tous les briefings",
    "Read" to "Lu",
    "Done" to "Terminé",
    "Later" to "Plus tard",
    "Failed" to "Échec",
    "Unread" to "Non lu",
    "Earlier" to "Plus tôt",
    "No briefings yet" to "Aucun briefing pour l’instant",
    "When your agent sums up your day, or a scheduled job runs, its briefing lands here and stays for a week." to
        "Quand votre agent résume votre journée, ou qu’un job planifié tourne, son briefing arrive ici et y reste une semaine.",
    "Hidden Jobs" to "Jobs masqués",
    "Show Again" to "Réafficher",
    "Delete" to "Supprimer",
    "Keep" to "Garder",
    "Nothing on the calendar." to "Rien au calendrier.",
    "A clear week." to "Une semaine dégagée.",
    "Nothing scheduled" to "Rien de prévu",

    // La feuille d'un briefing et son menu.
    "Run Failed" to "Exécution échouée",
    "Week Ahead" to "La semaine à venir",
    "Morning Briefing" to "Briefing du matin",
    "Heads-Up" to "Alerte",
    "Briefing" to "Briefing",
    "This run failed. Its words above are what it managed to say." to
        "Cette exécution a échoué. Ses mots ci-dessus sont ce qu’elle a réussi à dire.",
    "Change Time…" to "Changer l’heure…",
    "Edit Job…" to "Modifier le job…",
    "Open the Run's Chat" to "Ouvrir la conversation de l’exécution",
    "Tell Your Agent" to "Dites-le à votre agent",
    "Notifications" to "Notifications",
    "Notify Me" to "Me notifier",
    "A notification, and a card over your chats." to "Une notification, et une carte au-dessus de vos conversations.",
    "In Briefings Only" to "Dans les briefings seulement",
    "No notification. It waits in Briefings." to "Aucune notification. Il attend dans les briefings.",
    "Don't Send" to "Ne pas envoyer",
    "It doesn't reach this phone at all." to "Il n’atteint pas ce téléphone du tout.",
    "Was this useful?" to "Était-ce utile ?",
    "Was this a good time to tell you?" to "Était-ce un bon moment pour vous le dire ?",
    "Useful" to "Utile",
    "Not Useful" to "Pas utile",
    "Good time" to "Bon moment",
    "Bad time" to "Mauvais moment",
    "Read it later" to "Le lire plus tard",
    "In an Hour" to "Dans une heure",
    "This Evening" to "Ce soir",
    "Tomorrow Morning" to "Demain matin",
    "This Weekend" to "Ce week-end",

    // Changer l'heure, modifier un job.
    "Kept as it stands — Redde can't read this schedule." to
        "Conservé tel quel — Redde ne sait pas lire cet horaire.",
    "Save" to "Enregistrer",
    "Every" to "Toutes les",
    "What it is asked to do" to "Ce qu’on lui demande de faire",
    "Paused" to "En pause",
    "Delete this job?" to "Supprimer ce job ?",
    "Delete Job" to "Supprimer le job",

    // Your Day et ses jobs quotidiens.
    "Your Day" to "Votre journée",
    "The briefings your agent sends, and when." to "Les briefings que votre agent envoie, et quand.",
    "Reading your Hermes…" to "Lecture de votre Hermes…",
    "Times, options and calendars live in Times & Options." to
        "Les heures, les options et les calendriers vivent dans Heures et options.",
    "From Your Other Jobs" to "De vos autres jobs",
    "Scheduled jobs that send a briefing, and how each one reaches you. Hidden ones stop coming." to
        "Les jobs planifiés qui envoient un briefing, et la façon dont chacun vous atteint. Ceux qui sont masqués cessent d’arriver.",
    "Past Briefings" to "Briefings passés",
    "Briefing Taps Open the Run" to "Toucher un briefing ouvre son exécution",
    "A briefing's notification opens the conversation its run happened in, instead of the briefing." to
        "La notification d’un briefing ouvre la conversation où son exécution a eu lieu, au lieu du briefing.",
    "On" to "Activé",
    "Off" to "Désactivé",
    "Time" to "Heure",
    "Run Now" to "Lancer maintenant",
    "Run it now?" to "Le lancer maintenant ?",
    "Sent — watch for its briefing." to "Envoyé — guettez son briefing.",
    "Last run" to "Dernière exécution",
    "It didn't finish." to "Il ne s’est pas terminé.",
    "It hasn't run yet." to "Il n’a pas encore tourné.",
    "Calendars" to "Calendriers",
    "All calendars" to "Tous les calendriers",
    "A calendar's name" to "Le nom d’un calendrier",
    "Add" to "Ajouter",
    "Remove" to "Retirer",
    "Only events in the calendars named here count. With none named, all of them do." to
        "Seuls les événements des calendriers nommés ici comptent. Sans aucun nom, tous comptent.",

    // Les six jobs quotidiens : leurs titres, détails et options (`DailyJob`).
    "Morning Ideas" to "Idées du matin",
    "Ideas to start the day, from your notes and what's ahead." to
        "Des idées pour commencer la journée, de vos notes et de ce qui s’en vient.",
    "Heads-Ups" to "Alertes",
    "A nudge before each thing on your calendar, in time to leave for it." to
        "Un rappel avant chaque chose à votre calendrier, à temps pour partir.",
    "Evening Wrap-Up" to "Bilan du soir",
    "How the day went, and what tomorrow asks of you." to
        "Comment la journée s’est passée, et ce que demain vous demande.",
    "Routine Suggestions" to "Suggestions de routines",
    "Routines your days keep suggesting, offered once a week." to
        "Les routines que vos journées ne cessent de suggérer, offertes une fois par semaine.",
    "When You've Gone Quiet" to "Quand vous vous taisez",
    "A word when you've been quiet a long while, in case something's wrong." to
        "Un mot quand vous êtes silencieux depuis longtemps, au cas où quelque chose n’irait pas.",
    "Minutes before" to "Minutes avant",
    "Quiet for" to "Silence pendant",
    "min" to "min",
)
