package com.slimene.easypark.model;

public class Vehicle {
    private String vehicleId;
    private String clientId;
    private String plate;
    private String brand;
    private String type; // "voiture" or "moto"

    public Vehicle() {
    }

    public Vehicle(String vehicleId, String clientId, String plate, String brand, String type) {
        this.vehicleId = vehicleId;
        this.clientId = clientId;
        this.plate = plate;
        this.brand = brand;
        this.type = type != null ? type : "voiture";
    }

    public Vehicle(String vehicleId, String clientId, String plate, String brand) {
        this(vehicleId, clientId, plate, brand, "voiture");
    }

    public String getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(String vehicleId) {
        this.vehicleId = vehicleId;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getPlate() {
        return plate;
    }

    public void setPlate(String plate) {
        this.plate = plate;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getType() {
        return type != null ? type : "voiture";
    }

    public void setType(String type) {
        this.type = type;
    }
}
