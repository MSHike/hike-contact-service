package com.hike.contact.tenant.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class UserPhonebookId implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long userId;
    private String hashedPhone;

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UserPhonebookId that = (UserPhonebookId) o;
        return Objects.equals(userId, that.userId) && Objects.equals(hashedPhone, that.hashedPhone);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, hashedPhone);
    }
}
