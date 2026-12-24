package org.springframework.boot.webmvc.actuate.endpoint.web;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 测试固件：模拟 Boot 4 Actuator 端点（返回 byte[] / 文本，保持原生契约）。
 */
@RestController
public class FakeActuatorController {

    @GetMapping(value = "/fake-actuator/prometheus", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<byte[]> prometheus() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/plain; version=0.0.4; charset=utf-8"))
                .body("# HELP demo_metric demo\n# TYPE demo_metric counter\ndemo_metric 1\n".getBytes());
    }
}
