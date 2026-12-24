package com.dellivery.shipment;

import jakarta.persistence.*;

@Entity
@Table(name = "brand_configs")
public class BrandConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String brandName;

    @Column(nullable = false)
    private String enabledLanguages = "en,hi,hinglish,ta";

    @Column(nullable = false)
    private int reminderDelayMinutes = 180;

    @Column(nullable = false)
    private int maxReminders = 1;

    @Column(nullable = false)
    private boolean prepaidConversionEnabled = true;

    public BrandConfig() {}

    public BrandConfig(String brandName, String enabledLanguages, int reminderDelayMinutes,
                       int maxReminders, boolean prepaidConversionEnabled) {
        this.brandName = brandName;
        this.enabledLanguages = enabledLanguages;
        this.reminderDelayMinutes = reminderDelayMinutes;
        this.maxReminders = maxReminders;
        this.prepaidConversionEnabled = prepaidConversionEnabled;
    }

    public Long getId() { return id; }
    public String getBrandName() { return brandName; }
    public String getEnabledLanguages() { return enabledLanguages; }
    public int getReminderDelayMinutes() { return reminderDelayMinutes; }
    public int getMaxReminders() { return maxReminders; }
    public boolean isPrepaidConversionEnabled() { return prepaidConversionEnabled; }
}
