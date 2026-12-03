package com.eventsphere.user.repository;

import com.eventsphere.user.entity.UserRole;
import com.eventsphere.user.entity.UserRoleId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole, UserRoleId> {

    List<UserRole> findByUser_UserId(Long userId);

    boolean existsByUser_UserIdAndRole_RoleName(Long userId, String roleName);
}
