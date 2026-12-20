package com.elisei.youtube_outliers_agent;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Sirve las páginas legales sin exigir la extensión .html en la URL.
 * El fichero físico está en src/main/resources/static/legal/*.html.
 */
@Controller
public class LegalController {

    @GetMapping("/legal/privacidad")
    public String privacidad() {
        return "forward:/legal/privacidad.html";
    }

    @GetMapping("/legal/terminos")
    public String terminos() {
        return "forward:/legal/terminos.html";
    }
}
