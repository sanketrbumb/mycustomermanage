package com.yourowncrm.controller;
import com.yourowncrm.model.Resource;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.service.ResourceService;

import org.springframework.data.domain.*;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController @RequestMapping("/api/resources") public class ResourceController {
    private final ResourceService service;
    private final JwtTokenProvider jwtProvider;
    @org.springframework.beans.factory.annotation.Autowired
    public ResourceController(ResourceService service, JwtTokenProvider jwtProvider) {
        this.service = service;
        this.jwtProvider = jwtProvider;
    }


    @GetMapping
    public List<Resource> getAll(@RequestHeader("Authorization") String t) {
        return service.getAll(tid(t));
    }
    @GetMapping("/{id}")
    public Resource getById(@RequestHeader("Authorization") String t, @PathVariable Long id) {
        return service.getById(tid(t), id);
    }
    @PostMapping
    @PreAuthorize("hasAuthority('RESOURCE_MANAGE')")
    public ResponseEntity<Resource> create(@RequestHeader("Authorization") String t,
                                       @RequestBody Map<String,Object> req) {
        return ResponseEntity.status(201).body(service.create(tid(t), req));
    }
    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('RESOURCE_MANAGE')")
    public Resource update(@RequestHeader("Authorization") String t,
                       @PathVariable Long id, @RequestBody Map<String,Object> req) {
        return service.update(tid(t), id, req);
    }
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('RESOURCE_MANAGE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestHeader("Authorization") String t, @PathVariable Long id) {
        service.deactivate(tid(t), id);
    }
    
    private UUID tid(String h) { return jwtProvider.getTenantId(h.substring(7)); }
}
