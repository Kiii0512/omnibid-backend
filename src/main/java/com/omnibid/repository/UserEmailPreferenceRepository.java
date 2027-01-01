package com.omnibid.repository;

import com.omnibid.entity.UserEmailPreference;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserEmailPreferenceRepository extends JpaRepository<UserEmailPreference, Long> {
}
