package com.noah.smartroom;

import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/** API REST: de sau nay lam web React. Thu: http://localhost:8080/api/state */
@RestController
@RequestMapping("/api")
public class StateController {

    private final RoomState state;
    private final MqttService mqtt;

    public StateController(RoomState state, MqttService mqtt) {
        this.state = state;
        this.mqtt = mqtt;
    }

    @GetMapping("/state")
    public Map<String, Object> state() {
        Map<String, Object> m = new HashMap<>();
        m.put("temperature", state.getTemperature());
        m.put("humidity", state.getHumidity());
        m.put("lux", state.getLux());
        m.put("ledOn", state.isLedOn());
        m.put("lastSeen", state.getLastSeen());
        return m;
    }

    @PostMapping("/led/{on}")
    public Map<String, Object> led(@PathVariable boolean on) {
        mqtt.sendLed(on);
        return Map.of("ledOn", on);
    }
}
