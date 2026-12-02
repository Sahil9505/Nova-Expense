package com.nova.finance.account;

import com.nova.common.BaseEntity;
import com.nova.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A user-owned financial account (cash, bank, card, wallet). The {@code balance}
 * is the source of truth for the user's money in this account and is kept in sync
 * with transactions by the transaction service.
 */
@Entity
@Table(name = "accounts")
@Getter
@Setter
@NoArgsConstructor
public class Account extends BaseEntity {

    /** Account kinds supported by Nova. Stored as the string value in {@code type}. */
    public enum Type {
        CASH, CHECKING, SAVINGS, CREDIT_CARD, WALLET
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Type type;

    @Column(nullable = false, length = 8)
    private String currency;

    @Column(nullable = false, precision = 18, scale = 4)
    private BigDecimal balance;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    private String institution;

    @Column(length = 32)
    private String color;

    @Column(length = 64)
    private String icon;

    /**
     * Optimistic-locking version. Every balance mutation (transaction create,
     * update, delete, transfer, or a direct account edit) increments this value.
     * A concurrent writer that read a stale balance fails its update instead of
     * silently overwriting the other writer's change.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public Account(User user, String name, Type type, String currency, BigDecimal balance) {
        this.user = user;
        this.name = name;
        this.type = type;
        this.currency = currency;
        this.balance = balance;
        this.active = true;
    }
}
