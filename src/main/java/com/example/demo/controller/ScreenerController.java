package com.example.demo.controller;

import com.example.demo.service.ScreenerService;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/screener")
@CrossOrigin(origins = {"http://localhost:4200", "https://myproject-1-vf3w.onrender.com"})
public class ScreenerController {
    private final ScreenerService screenerService;

    public ScreenerController(ScreenerService screenerService) {
        this.screenerService = screenerService;
    }

    @GetMapping("/winners")
    public ScreenerService.ScreenerSnapshot winners() {
        return screenerService.loadWinners();
    }
}
