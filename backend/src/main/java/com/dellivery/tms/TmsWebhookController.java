package com.dellivery.tms;

import com.dellivery.tms.TmsDtos.TmsWebhookPayload;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/webhooks")
public class TmsWebhookController {

    private final TmsService tmsService;

    public TmsWebhookController(TmsService tmsService) {
        this.tmsService = tmsService;
    }

    @PostMapping("/tms")
    public ResponseEntity<Map<String, Object>> receiveNdrWebhook(@RequestBody TmsWebhookPayload payload) {
        var created = tmsService.ingestNdr(
                payload.ndrId(), payload.awb(), payload.brand(), payload.reasonCode(),
                payload.paymentMode(), payload.codAmount(), payload.customerName(),
                payload.customerPhone(), payload.customerPincode(), payload.customerCity(),
                payload.attemptedAt(), payload.preferredLanguage());
        return ResponseEntity.ok(Map.of(
                "accepted", true,
                "ingested", created.isPresent(),
                "awb", payload.awb() == null ? "" : payload.awb()
        ));
    }
}
