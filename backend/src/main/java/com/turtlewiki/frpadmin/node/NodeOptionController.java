package com.turtlewiki.frpadmin.node;

import com.turtlewiki.frpadmin.common.ApiResult;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/node-options")
@RequiredArgsConstructor
public class NodeOptionController {

    private final NodeService nodeService;

    @GetMapping
    public ApiResult<List<NodeDtos.Option>> options() {
        return ApiResult.ok(nodeService.options());
    }
}
