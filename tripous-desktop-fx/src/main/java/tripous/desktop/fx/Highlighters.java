/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Locale;

import tripous.Strings;

/** Identifies desktop syntax modes independently of the editor implementation. */
public final class Highlighters {
    //  ● Construction
    /** Prevents instantiation. */
    private Highlighters() {
    }

    //  ● Lookup
    /** Recognizes an extension with or without its leading dot. Unknown extensions select plain text. */
    public static HighlightMode findByExtension(String extension) {
        String key = Strings.trim(extension).toLowerCase(Locale.ROOT);
        return switch (key.startsWith(".") ? key.substring(1) : key) {
            case "cs" -> HighlightMode.CSharp;
            case "js" -> HighlightMode.Javascript;
            case "htm", "html" -> HighlightMode.HTML;
            case "boo" -> HighlightMode.Boo;
            case "atg" -> HighlightMode.Coco;
            case "css" -> HighlightMode.CSS;
            case "c", "h", "cc", "cpp", "hpp" -> HighlightMode.Cpp;
            case "java" -> HighlightMode.Java;
            case "ps1", "psm1", "psd1" -> HighlightMode.PowerShell;
            case "php" -> HighlightMode.PHP;
            case "py", "pyw" -> HighlightMode.Python;
            case "sql" -> HighlightMode.SQL;
            case "vb" -> HighlightMode.VB;
            case "xml", "xsl", "xslt", "xsd", "manifest", "config", "addin", "xshd", "wxs", "wxi",
                    "wxl", "proj", "csproj", "vbproj", "ilproj", "booproj", "build", "xfrm", "targets",
                    "xaml", "xpt", "xft", "map", "wsdl", "disco", "ps1xml", "nuspec" -> HighlightMode.XML;
            case "md" -> HighlightMode.Markdown;
            case "json" -> HighlightMode.JSON;
            default -> HighlightMode.None;
        };
    }
    /** Returns whether the desktop editor provides coloring rules for this mode. */
    public static boolean supports(HighlightMode mode) {
        return mode == HighlightMode.SQL || mode == HighlightMode.Markdown;
    }
}
