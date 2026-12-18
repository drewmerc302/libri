package libri.engine.xml

import libri.engine.port.*

/**
 * Named character references (`&nbsp;`, `&mdash;`): all of HTML 4's and the HTML standard's names books use beside
 * them, typed in from the standards. The standard's rarer names (mostly mathematics) are left out.
 */
object Entities {
    private val table = HashMap<String, Int>(1024)
    private val legacy = HashSet<String>()
    private val LEGACY_EXTRA = setOf("AMP", "LT", "GT", "QUOT", "COPY", "REG")
    private var legacyEnd = 0

    init {
        add(
            "amp 38 lt 60 gt 62 quot 34 apos 39 nbsp 160 iexcl 161 cent 162 pound 163 curren 164 yen 165 brvbar 166 sect 167 uml 168 copy 169 " +
                "ordf 170 laquo 171 not 172 shy 173 reg 174 macr 175 deg 176 plusmn 177 sup2 178 sup3 179 acute 180 micro 181 para 182 middot 183 cedil 184 " +
                "sup1 185 ordm 186 raquo 187 frac14 188 frac12 189 frac34 190 iquest 191 Agrave 192 Aacute 193 Acirc 194 Atilde 195 Auml 196 Aring 197 AElig 198 " +
                "Ccedil 199 Egrave 200 Eacute 201 Ecirc 202 Euml 203 Igrave 204 Iacute 205 Icirc 206 Iuml 207 ETH 208 Ntilde 209 Ograve 210 Oacute 211 Ocirc 212 " +
                "Otilde 213 Ouml 214 times 215 Oslash 216 Ugrave 217 Uacute 218 Ucirc 219 Uuml 220 Yacute 221 THORN 222 szlig 223 agrave 224 aacute 225 acirc 226 " +
                "atilde 227 auml 228 aring 229 aelig 230 ccedil 231 egrave 232 eacute 233 ecirc 234 euml 235 igrave 236 iacute 237 icirc 238 iuml 239 eth 240 " +
                "ntilde 241 ograve 242 oacute 243 ocirc 244 otilde 245 ouml 246 divide 247 oslash 248 ugrave 249 uacute 250 ucirc 251 uuml 252 yacute 253 thorn 254 yuml 255",
        )
        legacyEnd = table.size
        add(
            "AMP 38 LT 60 GT 62 QUOT 34 COPY 169 REG 174 " +
                "OElig 338 oelig 339 Scaron 352 scaron 353 Yuml 376 fnof 402 circ 710 tilde 732 ensp 8194 emsp 8195 thinsp 8201 zwnj 8204 zwj 8205 " +
                "lrm 8206 rlm 8207 ndash 8211 mdash 8212 lsquo 8216 rsquo 8217 sbquo 8218 ldquo 8220 rdquo 8221 bdquo 8222 dagger 8224 Dagger 8225 bull 8226 " +
                "hellip 8230 permil 8240 prime 8242 Prime 8243 lsaquo 8249 rsaquo 8250 oline 8254 frasl 8260 euro 8364 image 8465 weierp 8472 real 8476 " +
                "trade 8482 alefsym 8501 larr 8592 uarr 8593 rarr 8594 darr 8595 harr 8596 crarr 8629 lArr 8656 uArr 8657 rArr 8658 dArr 8659 hArr 8660 " +
                "forall 8704 part 8706 exist 8707 empty 8709 nabla 8711 isin 8712 notin 8713 ni 8715 prod 8719 sum 8721 minus 8722 lowast 8727 radic 8730 " +
                "prop 8733 infin 8734 ang 8736 and 8743 or 8744 cap 8745 cup 8746 int 8747 there4 8756 sim 8764 cong 8773 asymp 8776 ne 8800 equiv 8801 " +
                "le 8804 ge 8805 sub 8834 sup 8835 nsub 8836 sube 8838 supe 8839 oplus 8853 otimes 8855 perp 8869 sdot 8901 lceil 8968 rceil 8969 " +
                "lfloor 8970 rfloor 8971 lang 10216 rang 10217 loz 9674 spades 9824 clubs 9827 hearts 9829 diams 9830 " +
                "Alpha 913 Beta 914 Gamma 915 Delta 916 Epsilon 917 Zeta 918 Eta 919 Theta 920 Iota 921 Kappa 922 Lambda 923 Mu 924 Nu 925 Xi 926 " +
                "Omicron 927 Pi 928 Rho 929 Sigma 931 Tau 932 Upsilon 933 Phi 934 Chi 935 Psi 936 Omega 937 alpha 945 beta 946 gamma 947 delta 948 " +
                "epsilon 949 zeta 950 eta 951 theta 952 iota 953 kappa 954 lambda 955 mu 956 nu 957 xi 958 omicron 959 pi 960 rho 961 sigmaf 962 sigma 963 " +
                "tau 964 upsilon 965 phi 966 chi 967 psi 968 omega 969 thetasym 977 upsih 978 piv 982 " +
                "Tab 9 NewLine 10 excl 33 num 35 dollar 36 percnt 37 lpar 40 rpar 41 ast 42 plus 43 comma 44 period 46 sol 47 colon 58 semi 59 equals 61 " +
                "quest 63 commat 64 lsqb 91 lbrack 91 bsol 92 rsqb 93 rbrack 93 Hat 94 lowbar 95 grave 96 lcub 123 lbrace 123 verbar 124 vert 124 rcub 125 " +
                "rbrace 125 half 189 centerdot 183 hyphen 8208 dash 8208 horbar 8213 Vert 8214 nldr 8229 mldr 8230 bullet 8226 lsquor 8218 rsquor 8217 " +
                "ldquor 8222 rdquor 8221 emsp13 8196 emsp14 8197 numsp 8199 puncsp 8200 hairsp 8202 ThinSpace 8201 MediumSpace 8287 ZeroWidthSpace 8203 " +
                "NoBreak 8288 nbsp 160 NonBreakingSpace 160 ell 8467 copysr 8471 incare 8453 numero 8470 ohm 937 mho 8487 angst 197 " +
                "fflig 64256 filig 64257 fllig 64258 ffilig 64259 ffllig 64260 check 10003 checkmark 10003 cross 10007 star 9734 starf 9733 " +
                "phone 9742 female 9792 male 9794 flat 9837 natural 9838 sharp 9839 sung 9834 laquo 171 raquo 187 " +
                "rarrw 8605 larrhk 8617 rarrhk 8618 nearr 8599 nwarr 8598 searr 8600 swarr 8601 map 8614 compfn 8728 setminus 8726 " +
                "times 215 div 247 pm 177 mp 8723 leq 8804 geq 8805 neq 8800 approx 8776 ap 8776 sime 8771 nsim 8769 Sum 8721 Product 8719 " +
                "deg 176 micro 181 middot 183 Dot 168 die 168 uml 168 strns 175 caret 8257 bigstar 9733 squ 9633 square 9633 squf 9642 blacksquare 9642 " +
                "cir 9675 utrif 9652 dtrif 9662 ltrif 9666 rtrif 9656 utri 9653 dtri 9663 ltri 9667 rtri 9657 diamond 8900 lozenge 9674 " +
                "Ccaron 268 ccaron 269 Dcaron 270 dcaron 271 Ecaron 282 ecaron 283 Ncaron 327 ncaron 328 Rcaron 344 rcaron 345 Tcaron 356 tcaron 357 " +
                "Zcaron 381 zcaron 382 Uring 366 uring 367 Abreve 258 abreve 259 Acirc 194 Scedil 350 scedil 351 Tcedil 354 tcedil 355 " +
                "Lstrok 321 lstrok 322 Aogon 260 aogon 261 Eogon 280 eogon 281 Sacute 346 sacute 347 Zacute 377 zacute 378 Zdot 379 zdot 380 " +
                "Nacute 323 nacute 324 Cacute 262 cacute 263 Odblac 336 odblac 337 Udblac 368 udblac 369 Gbreve 286 gbreve 287 Idot 304 imath 305 inodot 305 " +
                "Amacr 256 amacr 257 Emacr 274 emacr 275 Imacr 298 imacr 299 Omacr 332 omacr 333 Umacr 362 umacr 363 IJlig 306 ijlig 307 " +
                "Lmidot 319 lmidot 320 ENG 330 eng 331 Gcedil 290 Kcedil 310 kcedil 311 Lcedil 315 lcedil 316 Ncedil 325 ncedil 326 Rcedil 342 rcedil 343",
        )
    }

    private fun add(pairs: String) {
        val parts = pairs.split(' ')
        var i = 0
        while (i + 1 < parts.size) {
            if (legacyEnd == 0 || parts[i] in LEGACY_EXTRA) legacy.add(parts[i])
            table.putIfAbsent(parts[i], parts[i + 1].toInt())
            i += 2
        }
    }

    /** The code point for a name (without `&` and `;`), or -1. */
    fun named(chars: CharArray, start: Int, end: Int): Int = table[String(chars, start, end - start)] ?: -1

    /** Whether the name may stand without its `;` (the Latin-1 names and the five of XML, in either case), as the HTML standard allows. */
    fun isLegacy(chars: CharArray, start: Int, end: Int): Boolean = String(chars, start, end - start) in legacy

    /** Whether the name is one of the five XML itself defines. */
    fun isXml(chars: CharArray, start: Int, end: Int): Boolean = when (end - start) {
        2 -> (chars[start] == 'l' || chars[start] == 'g') && chars[start + 1] == 't'
        3 -> chars[start] == 'a' && chars[start + 1] == 'm' && chars[start + 2] == 'p'
        4 -> String(chars, start, 4).let { it == "quot" || it == "apos" }
        else -> false
    }

}
