package libri.engine.css

import libri.engine.port.*

/**
 * The engine's own sheet: what HTML elements look like before a book says anything. Written for books,
 * from the HTML standard's rendering section: block elements, headings, lists, quotes, emphasis.
 */
object EngineSheet {
    const val CSS =
        "html,body,div,p,h1,h2,h3,h4,h5,h6,blockquote,ul,ol,section,article,header,footer,nav,aside,figure,figcaption,hr,pre," +
            "tbody,thead,tfoot,caption,dl,dt,dd,address,center,form,main,hgroup,details,summary,dialog,fieldset,legend{display:block}li{display:list-item}" +
            "table{display:table}tr{display:table-row}td,th{display:table-cell}col,colgroup{display:none}td,th{padding:1px}" +
            "head,script,style,title,meta,link,template,rp{display:none}svg{display:block}" +
            // What a browser hides, and code apart from the text: a nav file's hidden page list, MathML's TeX source.
            "[hidden],annotation,annotation-xml{display:none}pre,code,kbd,samp,tt{font-family:monospace}" +
            "body{margin:0}" +
            "p{margin:1em 0}" +
            "h1{font-size:2em;margin:.67em 0;font-weight:bold}h2{font-size:1.5em;margin:.83em 0;font-weight:bold}" +
            "h3{font-size:1.17em;margin:1em 0;font-weight:bold}h4{margin:1.33em 0;font-weight:bold}" +
            "h5{font-size:.83em;margin:1.67em 0;font-weight:bold}h6{font-size:.67em;margin:2.33em 0;font-weight:bold}" +
            "blockquote,figure{margin:1em 40px}ul,ol{margin:1em 0;padding-left:40px}dd{margin-left:40px}pre{margin:1em 0;white-space:pre}" +
            "ul{list-style-type:disc}ol{list-style-type:decimal}ul ul,ol ul{list-style-type:circle}" +
            "ul ul ul,ul ol ul,ol ul ul,ol ol ul{list-style-type:square}ul ul,ul ol,ol ul,ol ol{margin-top:0;margin-bottom:0}" +
            "hr{margin:.5em 0}" +
            "i,em,cite,var,dfn,address{font-style:italic}b,strong,th{font-weight:bold}" +
            "small,sub,sup{font-size:smaller}big{font-size:larger}sub{vertical-align:sub}sup{vertical-align:super}" +
            "u,ins{text-decoration:underline}s,strike,del{text-decoration:line-through}center,th,caption{text-align:center}"

    /** Over [CSS] in Libri's way of setting a book: quotes, figures and lists set in by 1.6 em, not 40 px, to suit a small screen at any size. */
    const val LIBRI = "blockquote,figure{margin-left:1.6em;margin-right:1.6em}ul,ol{padding-left:1.6em}dd{margin-left:1.6em}"
}
