package com.elisei.youtube_outliers_agent;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class IaAnalisisService {

    private final RestClient restClient;

    private final String urlGemini;
    private final String urlOpenai;

    public IaAnalisisService(@org.springframework.beans.factory.annotation.Value("${gemini.api.url}") String urlGemini,
                             @org.springframework.beans.factory.annotation.Value("${openai.api.url}") String urlOpenai) {
        this.urlGemini = urlGemini;
        this.urlOpenai = urlOpenai;
        // Analizar vídeos tarda bastante más que una búsqueda.
        this.restClient = ClientesHttp.con(120).build();
    }

    public String analizar(List<OutlierResultado> videos, String proveedor, String claveCliente) {
        if (claveCliente == null || claveCliente.isBlank()) {
            return "Necesitas pegar tu propia clave de API para analizar.";
        }

        return switch (proveedor.toUpperCase()) {
            case "CHATGPT" -> analizarConChatGpt(videos, claveCliente);
            default -> analizarConGemini(videos, claveCliente);
        };
    }

    private String construirPromptCompleto(List<OutlierResultado> videos) {
        StringBuilder sb = new StringBuilder();
        sb.append("Eres un experto en estrategia de contenido de YouTube. ");
        sb.append("Te doy varios videos reales (canales nuevos con rendimiento anomalo) para que los veas y los analices de verdad: ");
        sb.append("tono de voz del narrador, ritmo de edicion, en que momento pide suscribirse, animaciones y efectos que usa. ");
        sb.append("Escribe un informe en markdown con titulos llamativos y estas secciones: ");
        sb.append("## Patron de titulos, ## Patron de miniaturas, ## Ritmo y edicion, ## Como piden suscribirse, ## Que replicar, ## Que evitar. ");
        sb.append("Datos de cada video:\n\n");
        for (OutlierResultado v : videos) {
            sb.append("- Titulo: \"").append(v.titulo()).append("\" | Canal: ").append(v.canal())
                    .append(" | Vistas: ").append(v.vistas()).append(" | Subs: ").append(v.suscriptores())
                    .append(" | Ratio: ").append(String.format("%.1f", v.ratio())).append("x\n");
        }
        return sb.toString();
    }

    private String construirPromptSoloTexto(List<OutlierResultado> videos) {
        StringBuilder sb = new StringBuilder();
        sb.append("Eres un experto en estrategia de contenido de YouTube. ");
        sb.append("Solo tienes titulo, canal, estadisticas y miniatura de cada video, NO el video real ni transcripcion. ");
        sb.append("NO inventes nada sobre tono de voz o ritmo de edicion que no puedas ver en la miniatura. ");
        sb.append("Escribe un informe en markdown con titulos llamativos y estas secciones: ");
        sb.append("## Patron de titulos, ## Patron de miniaturas, ## Que replicar, ## Que evitar. ");
        sb.append("Datos de cada video:\n\n");
        for (OutlierResultado v : videos) {
            sb.append("- Titulo: \"").append(v.titulo()).append("\" | Canal: ").append(v.canal())
                    .append(" | Vistas: ").append(v.vistas()).append(" | Subs: ").append(v.suscriptores())
                    .append(" | Ratio: ").append(String.format("%.1f", v.ratio())).append("x\n");
        }
        return sb.toString();
    }

    private String analizarConGemini(List<OutlierResultado> videos, String claveCliente) {
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("text", construirPromptCompleto(videos)));
        for (OutlierResultado v : videos) {
            parts.add(Map.of("file_data", Map.of("file_uri", v.videoUrl())));
        }

        Map<String, Object> body = Map.of("contents", List.of(Map.of("parts", parts)));

        try {
            Map<?, ?> respuesta = restClient.post()
                    .uri(urlGemini + "/v1beta/models/gemini-flash-latest:generateContent")
                    .header("x-goog-api-key", claveCliente)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);

            List<?> candidates = (List<?>) respuesta.get("candidates");
            Map<?, ?> primero = (Map<?, ?>) candidates.get(0);
            Map<?, ?> content = (Map<?, ?>) primero.get("content");
            List<?> partsRespuesta = (List<?>) content.get("parts");
            Map<?, ?> parte = (Map<?, ?>) partsRespuesta.get(0);
            return (String) parte.get("text");
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                return "Este analisis se genera con Gemini, usando tu propia clave de API. Has alcanzado el limite de uso de tu plan actual; puedes ampliarlo desde tu cuenta de Google.";
            }
            return "No se pudo completar el analisis con Gemini (" + e.getStatusCode() + "). Revisa que tu clave sea correcta.";
        } catch (Exception e) {
            return "No se pudo interpretar la respuesta de Gemini.";
        }
    }

    private String analizarConChatGpt(List<OutlierResultado> videos, String claveCliente) {
        List<Map<String, Object>> contenido = new ArrayList<>();
        contenido.add(Map.of("type", "text", "text", construirPromptSoloTexto(videos)));
        for (OutlierResultado v : videos) {
            contenido.add(Map.of("type", "image_url", "image_url", Map.of("url", v.thumbnailUrl())));
        }

        Map<String, Object> body = Map.of(
                "model", "gpt-4o-mini",
                "messages", List.of(Map.of("role", "user", "content", contenido))
        );

        try {
            Map<?, ?> respuesta = restClient.post()
                    .uri(urlOpenai + "/v1/chat/completions")
                    .header("Authorization", "Bearer " + claveCliente)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);

            List<?> choices = (List<?>) respuesta.get("choices");
            Map<?, ?> primero = (Map<?, ?>) choices.get(0);
            Map<?, ?> mensaje = (Map<?, ?>) primero.get("message");
            return (String) mensaje.get("content");
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                return "Has alcanzado el limite de uso de tu cuenta de ChatGPT. Revisa tu plan en platform.openai.com.";
            }
            return "No se pudo completar el analisis con ChatGPT (" + e.getStatusCode() + "). Revisa que tu clave sea correcta.";
        } catch (Exception e) {
            return "No se pudo interpretar la respuesta de ChatGPT.";
        }
    }
}