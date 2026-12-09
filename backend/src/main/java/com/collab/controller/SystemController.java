package com.collab.controller;

import com.collab.config.CollabProperties;
import com.collab.routing.NodeRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Small diagnostic endpoint used by the frontend status bar and operators. */
@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final CollabProperties properties;
    private final NodeRegistry nodeRegistry;

    public SystemController(CollabProperties properties, NodeRegistry nodeRegistry) {
        this.properties = properties;
        this.nodeRegistry = nodeRegistry;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        return Map.of(
                "nodeId", properties.nodeId(),
                "liveNodes", List.copyOf(nodeRegistry.liveNodes()),
                "configuredNodes", List.copyOf(nodeRegistry.configuredNodes()),
                "routingEnabled", properties.routing().enabled(),
                "kafkaEnabled", properties.kafka().enabled(),
                "snapshotInterval", properties.snapshot().interval(),
                "versionInterval", properties.version().interval(),
                "presenceTtlSeconds", properties.presence().ttl().toSeconds());
    }
}
