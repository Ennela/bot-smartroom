package com.noah.smartroom;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Ket noi MQTT: nhan du lieu tu ESP32, gui lenh xuong ESP32. */
@Service
public class MqttService {

    private static final Logger log = LoggerFactory.getLogger(MqttService.class);

    private final RoomState state;
    private final ApplicationEventPublisher events;

    @Value("${mqtt.broker}")
    private String broker;

    @Value("${room.prefix}")
    private String prefix;

    private MqttClient client;

    public MqttService(RoomState state, ApplicationEventPublisher events) {
        this.state = state;
        this.events = events;
    }

    /** Su kien: node vua gui mot gia tri moi. */
    public record SensorEvent(String field, String value) { }

    @PostConstruct
    public void connect() throws MqttException {
        String clientId = "server-" + UUID.randomUUID().toString().substring(0, 8);
        client = new MqttClient(broker, clientId, new MemoryPersistence());

        MqttConnectOptions opts = new MqttConnectOptions();
        opts.setAutomaticReconnect(true);
        opts.setCleanSession(true);

        client.setCallback(new MqttCallbackExtended() {
            @Override
            public void connectComplete(boolean reconnect, String serverURI) {
                try {
                    client.subscribe(prefix + "/#", 0);
                    log.info("MQTT {} - dang nghe {}/#", reconnect ? "ket noi lai" : "da ket noi", prefix);
                } catch (MqttException e) {
                    log.error("Loi subscribe", e);
                }
            }

            @Override
            public void connectionLost(Throwable cause) {
                log.warn("Mat ket noi MQTT: {}", cause.getMessage());
            }

            @Override
            public void messageArrived(String topic, MqttMessage msg) {
                String value = new String(msg.getPayload(), StandardCharsets.UTF_8);
                String field = topic.substring(prefix.length() + 1);   // vd "nhietdo"
                if (field.startsWith("lenh/")) {
                    return;   // bo qua lenh do chinh server gui
                }
                log.info("<< {} = {}", field, value);
                state.update(field, value);
                events.publishEvent(new SensorEvent(field, value));
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) { }
        });

        client.connect(opts);
    }

    /** Bat/tat den (relay 1). ESP32 tu chuyen sang che do thu cong. */
    public void sendLed(boolean on) {
        publish("lenh/led", on ? "1" : "0");
        state.setLedOn(on);
        state.setAutoMode(false);
    }

    /** Bat/tat quat (relay 2). */
    public void sendFan(boolean on) {
        publish("lenh/quat", on ? "1" : "0");
        state.setFanOn(on);
        state.setAutoMode(false);
    }

    /** Bat/tat che do tu dong tren ESP32. */
    public void sendAuto(boolean on) {
        publish("lenh/tudong", on ? "1" : "0");
        state.setAutoMode(on);
    }

    private void publish(String sub, String payload) {
        try {
            client.publish(prefix + "/" + sub, payload.getBytes(StandardCharsets.UTF_8), 0, false);
            log.info(">> {} = {}", sub, payload);
        } catch (MqttException e) {
            log.error("Loi gui MQTT", e);
        }
    }

    @PreDestroy
    public void close() throws MqttException {
        if (client != null && client.isConnected()) {
            client.disconnect();
        }
    }
}
