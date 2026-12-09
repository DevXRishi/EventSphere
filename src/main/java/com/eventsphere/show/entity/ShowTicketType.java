package com.eventsphere.show.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "show_ticket_types")
public class ShowTicketType {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ticket_type_id")
    private Long ticketTypeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "show_id", nullable = false)
    private Show show;

    @Column(name = "ticket_name", nullable = false, length = 100)
    private String ticketName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "price", nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "total_quantity", nullable = false)
    private Integer totalQuantity;

    @Column(name = "held_quantity", nullable = false)
    private Integer heldQuantity = 0;

    @Column(name = "sold_quantity", nullable = false)
    private Integer soldQuantity = 0;

    @Column(name = "sales_start_at")
    private Instant salesStartAt;

    @Column(name = "sales_end_at")
    private Instant salesEndAt;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public ShowTicketType() {
    }

    public ShowTicketType(Show show, String ticketName, String description, BigDecimal price, Integer totalQuantity) {
        this.show = show;
        this.ticketName = ticketName;
        this.description = description;
        this.price = price;
        this.totalQuantity = totalQuantity;
        this.heldQuantity = 0;
        this.soldQuantity = 0;
        this.active = true;
    }

    public Long getTicketTypeId() {
        return ticketTypeId;
    }

    public void setTicketTypeId(Long ticketTypeId) {
        this.ticketTypeId = ticketTypeId;
    }

    public Show getShow() {
        return show;
    }

    public void setShow(Show show) {
        this.show = show;
    }

    public String getTicketName() {
        return ticketName;
    }

    public void setTicketName(String ticketName) {
        this.ticketName = ticketName;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getTotalQuantity() {
        return totalQuantity;
    }

    public void setTotalQuantity(Integer totalQuantity) {
        this.totalQuantity = totalQuantity;
    }

    public Integer getHeldQuantity() {
        return heldQuantity;
    }

    public void setHeldQuantity(Integer heldQuantity) {
        this.heldQuantity = heldQuantity;
    }

    public Integer getSoldQuantity() {
        return soldQuantity;
    }

    public void setSoldQuantity(Integer soldQuantity) {
        this.soldQuantity = soldQuantity;
    }

    public Instant getSalesStartAt() {
        return salesStartAt;
    }

    public void setSalesStartAt(Instant salesStartAt) {
        this.salesStartAt = salesStartAt;
    }

    public Instant getSalesEndAt() {
        return salesEndAt;
    }

    public void setSalesEndAt(Instant salesEndAt) {
        this.salesEndAt = salesEndAt;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public int getAvailableQuantity() {
        int total = totalQuantity != null ? totalQuantity : 0;
        int held = heldQuantity != null ? heldQuantity : 0;
        int sold = soldQuantity != null ? soldQuantity : 0;
        return total - held - sold;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ShowTicketType other)) return false;
        return ticketTypeId != null && ticketTypeId.equals(other.ticketTypeId);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public String toString() {
        return "ShowTicketType{" +
                "ticketTypeId=" + ticketTypeId +
                ", ticketName='" + ticketName + '\'' +
                ", price=" + price +
                ", totalQuantity=" + totalQuantity +
                ", heldQuantity=" + heldQuantity +
                ", soldQuantity=" + soldQuantity +
                ", active=" + active +
                ", createdAt=" + createdAt +
                ", updatedAt=" + updatedAt +
                '}';
    }
}
