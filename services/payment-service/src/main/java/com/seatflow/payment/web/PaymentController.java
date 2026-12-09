package com.seatflow.payment.web;

import com.seatflow.payment.service.PaymentService;
import com.seatflow.payment.web.PaymentDtos.MyPayment;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payment")
@Tag(name = "Payments")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    @Operation(summary = "My payments, newest first (user id comes from the token)")
    @GetMapping("/payments/mine")
    public List<MyPayment> mine(@AuthenticationPrincipal Jwt jwt) {
        return service.findMine(Long.valueOf(jwt.getSubject())).stream().map(MyPayment::from).toList();
    }
}
