package libri.core

/** What the JVM gave, by name (the date tests compare every platform with it). */
val COLLATION_EXPECTED: Map<String, String> = mapOf(
    "finished title" to "#hashtag | 10 Things | 2 Things | Æon | ångström | Äpfel | apple | Apple | Book 02 | book 1 | Book 10 | Book 100 | Book 2 | eclair | Eclair | éclair | Écrit | Ostrich | Stefan | Ștefan | zebra | Zebra | Zoe | Zoë",
    "finished author" to "ångström | eclair | Écrit | Stefan | book 1 | Zebra | Book 02 | zebra | 10 Things | Apple | apple | Book 100 | #hashtag | 2 Things | Äpfel | éclair | Ostrich | Zoë | Æon | Zoe | Book 2 | Book 10 | Eclair | Ștefan",
    "finished date" to "Apple | Book 10 | Book 100 | eclair | Ștefan | Zoe | #hashtag | Æon | apple | book 1 | Eclair | Zoë | 2 Things | ångström | Book 02 | éclair | Ostrich | Zebra | 10 Things | Äpfel | Book 2 | Écrit | Stefan | zebra",
    "finished stars" to "Ștefan | book 1 | Ostrich | Äpfel | Apple | Zoe | #hashtag | Book 02 | Écrit | eclair | apple | Zoë | 2 Things | Book 2 | Book 10 | Eclair | ångström | Zebra | 10 Things | Book 100 | Æon | éclair | Stefan | zebra",
    "arrange title" to "#hashtag | 10 Things | 2 Things | Æon | ångström | Äpfel | apple | Apple | Book 02 | book 1 | Book 10 | Book 100 | Book 2 | eclair | Eclair | éclair | Écrit | Ostrich | Stefan | Ștefan | zebra | Zebra | Zoe | Zoë",
    "natural order" to "a9 | a10 | a010 | B.mp3 | b.mp3 | chapter 1.mp3 | Chapter 2.mp3 | Chapter 02.mp3 | Chapter 10.mp3 | Chapter 100.mp3 | Eclair 3.mp3 | Éclair 3.mp3",
    "chapter titles" to "The Beginning | Chapter 03 | Track 3 | Ünïcode Tïtle | Éclair | countofmontecristo 001 dumas 64kb",
    "shelf title" to "#hashtag | Æon | ångström | Äpfel | apple | Apple | book 1 | Book 2 | Book 02 | Book 10 | Book 100 | éclair | Eclair | eclair | Écrit | Ostrich | Ștefan | Stefan | zebra | Zebra | Zoë | Zoe | 2 Things | 10 Things",
    "shelf recent" to "Zoe | Zoë | Stefan | Ștefan | 2 Things | 10 Things | book 1 | Book 02 | Book 10 | Æon | Écrit | eclair | éclair | Äpfel | apple | Zebra | ångström | #hashtag | Book 100 | Book 2 | Ostrich | Eclair | Apple | zebra",
    "shelf added" to "Zoe | Zoë | ångström | Stefan | Ștefan | #hashtag | 2 Things | 10 Things | Book 100 | book 1 | Book 02 | Book 2 | Book 10 | Æon | Ostrich | Écrit | eclair | Eclair | éclair | Äpfel | Apple | apple | Zebra | zebra",
    "shelf unread" to "ångström | #hashtag | Book 100 | Book 2 | Ostrich | Eclair | Apple | zebra | Zoe | Zoë | Stefan | Ștefan | 2 Things | 10 Things | book 1 | Book 02 | Book 10 | Æon | Écrit | eclair | éclair | Äpfel | apple | Zebra",
    "shelf author" to "ÅSA Larsson | Asa Larsson | Bronte, Anne | Brontë, Emily | Delacroix | de la Cruz | Émile Zola | Emile Zola | O'Brien | OBrien | Ōe Kenzaburō | Oe Kenzaburo | ",
    "shelf progress then title" to "apple | éclair | Äpfel | eclair | Zebra | Apple | Eclair | zebra",
    "indexLetter" to "A E S O A S I L D T # X L # # # A Z",
    "collator primary" to "0 0 0 0 0 -1 1 0 1 -1 0",
    "keys primary" to "0 0 0 0 0 -1 1 0 1 -1 0",
    "collator secondary" to "0 -1 0 0 1 -1 1 -1 1 -1 -1",
    "keys secondary" to "0 -1 0 0 1 -1 1 -1 1 -1 -1",
    "collator tertiary" to "-1 -1 -1 -1 1 -1 1 -1 1 -1 -1",
    "keys tertiary" to "-1 -1 -1 -1 1 -1 1 -1 1 -1 -1",
)
