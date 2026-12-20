package com.elisei.youtube_outliers_agent;

import java.util.List;

public record AnalisisSolicitud(List<OutlierResultado> videos, String proveedor, String claveCliente) {
}