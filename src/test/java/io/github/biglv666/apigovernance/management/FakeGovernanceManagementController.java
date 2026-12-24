package io.github.biglv666.apigovernance.management;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 测试固件：模拟 api-governance 管理接口（返回原生 JSON 数组，不能被业务包络改写）。
 */
@RestController
public class FakeGovernanceManagementController {

    @GetMapping("/fake-governance/metrics")
    public List<Map<String, Object>> metrics() {
        return List.of(Map.of("apiKey", "com.x.A#get", "p99Ms", 42));
    }
}
