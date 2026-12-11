package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.ApiResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/clients")
@RequiredArgsConstructor
public class ClientController {

    private final ClientService clientService;

    @GetMapping
    public ApiResult<List<ClientDtos.Response>> list(@RequestParam(required = false) String keyword) {
        return ApiResult.ok(clientService.list(keyword));
    }

    @PostMapping
    public ApiResult<ClientDtos.Response> create(@Valid @RequestBody ClientDtos.CreateRequest request) {
        return ApiResult.ok(clientService.create(request));
    }

    @GetMapping("/{id}")
    public ApiResult<ClientDtos.Response> get(@PathVariable Long id) {
        return ApiResult.ok(clientService.get(id));
    }

    @PutMapping("/{id}")
    public ApiResult<ClientDtos.Response> update(@PathVariable Long id,
                                                 @Valid @RequestBody ClientDtos.UpdateRequest request) {
        return ApiResult.ok(clientService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        clientService.delete(id);
        return ApiResult.ok();
    }
}
