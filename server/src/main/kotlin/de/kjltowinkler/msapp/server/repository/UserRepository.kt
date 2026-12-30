package de.kjltowinkler.msapp.server.repository

import de.kjltowinkler.msapp.data.auth.RegisterRequest
import de.kjltowinkler.msapp.data.auth.UpdateProfileRequest
import de.kjltowinkler.msapp.data.auth.UserProfileDto
import de.kjltowinkler.msapp.data.task.UserSearchResultDto
import de.kjltowinkler.msapp.server.database.DatabaseFactory
import de.kjltowinkler.msapp.server.security.DataEncryptionService
import de.kjltowinkler.msapp.server.security.PasswordHasher
import java.sql.ResultSet
import java.util.UUID

data class UserRecord(
    val id: String,
    val username: String,
    val email: String,
    val studentId: String = "",
    val passwordHash: String,
    val passwordSalt: String,
    val fullName: String,
    val className: String,
    val schoolType: String,
    val classTeacher: String,
    val avatarType: String,
    val avatarColorHex: Long,
    val avatarUrl: String? = null,
    val role: String,
    val hasCustomPassword: Boolean = true,
    val initialPassword: String? = null,
    val isTwoFactorEnabled: Boolean = false,
    val twoFactorSecret: String? = null,
    val twoFactorTempSecret: String? = null,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDto(): UserProfileDto = UserProfileDto(
        id = id,
        username = username,
        email = email,
        studentId = studentId,
        fullName = fullName,
        className = className,
        schoolType = schoolType,
        classTeacher = classTeacher,
        avatarType = avatarType,
        avatarColorHex = avatarColorHex,
        avatarUrl = avatarUrl,
        role = role,
        hasCustomPassword = hasCustomPassword,
        initialPassword = if (!hasCustomPassword) initialPassword else null,
        isTwoFactorEnabled = isTwoFactorEnabled,
        createdAt = createdAt
    )
}

object UserRepository {

    private fun generateUniqueStudentId(conn: java.sql.Connection): String {
        for (i in 0 until 50) {
            val candidate = "#" + (100000 + (Math.random() * 900000).toInt())
            val exists = conn.prepareStatement("SELECT 1 FROM users WHERE student_id = ? LIMIT 1").use { stmt ->
                stmt.setString(1, candidate)
                stmt.executeQuery().use { rs -> rs.next() }
            }
            if (!exists) return candidate
        }
        return "#" + (System.currentTimeMillis() % 1000000L).toString().padStart(6, '0')
    }

    private fun mapResultSet(rs: ResultSet): UserRecord {
        val hasCustom = runCatching { rs.getBoolean("has_custom_password") }.getOrDefault(true)
        val is2fa = runCatching { rs.getBoolean("is_two_factor_enabled") }.getOrDefault(false)
        val sId = runCatching { rs.getString("student_id") ?: "" }.getOrDefault("")
        val secret = runCatching { rs.getString("two_factor_secret")?.let { DataEncryptionService.decrypt(it) } }.getOrNull()
        val tempSecret = runCatching { rs.getString("two_factor_temp_secret")?.let { DataEncryptionService.decrypt(it) } }.getOrNull()
        val initPw = if (!hasCustom) {
            runCatching {
                rs.getString("initial_password")?.let { raw ->
                    if (raw.isNotBlank()) DataEncryptionService.decrypt(raw) else null
                }
            }.getOrNull()
        } else {
            null
        }
        return UserRecord(
            id = rs.getString("id"),
            username = rs.getString("username"),
            email = rs.getString("email"),
            studentId = sId,
            passwordHash = rs.getString("password_hash"),
            passwordSalt = rs.getString("password_salt"),
            fullName = rs.getString("full_name"),
            className = rs.getString("class_name"),
            schoolType = rs.getString("school_type"),
            classTeacher = rs.getString("class_teacher"),
            avatarType = rs.getString("avatar_type"),
            avatarColorHex = rs.getLong("avatar_color_hex"),
            avatarUrl = runCatching { rs.getString("avatar_url") }.getOrNull(),
            role = rs.getString("role"),
            hasCustomPassword = hasCustom,
            initialPassword = initPw,
            isTwoFactorEnabled = is2fa,
            twoFactorSecret = secret,
            twoFactorTempSecret = tempSecret,
            createdAt = rs.getLong("created_at"),
            updatedAt = rs.getLong("updated_at")
        )
    }

    suspend fun findByUsernameOrEmail(identifier: String): UserRecord? = DatabaseFactory.read { conn ->
        findByUsernameOrEmailSync(conn, identifier)
    }

    suspend fun findById(id: String): UserRecord? = DatabaseFactory.read { conn ->
        val sql = "SELECT * FROM users WHERE id = ? LIMIT 1;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, id)
            stmt.executeQuery().use { rs ->
                if (rs.next()) mapResultSet(rs) else null
            }
        }
    }

    suspend fun createUser(
        request: RegisterRequest,
        role: String = "USER",
        hasCustomPassword: Boolean = true,
        isTwoFactorEnabled: Boolean = false,
        studentId: String = ""
    ): UserRecord = DatabaseFactory.write { conn ->
        val existing = findByUsernameOrEmailSync(conn, request.username) ?: findByUsernameOrEmailSync(conn, request.email)
        if (existing != null) {
            throw IllegalArgumentException("Benutzername oder E-Mail ist bereits vergeben.")
        }

        val finalStudentId = if (studentId.isNotBlank()) {
            if (studentId.startsWith("#")) studentId else "#$studentId"
        } else {
            generateUniqueStudentId(conn)
        }

        val effectivePassword = if (request.password.isNotBlank()) {
            request.password
        } else {
            PasswordHasher.generateInitialPassword()
        }

        val id = UUID.randomUUID().toString()
        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hashPassword(effectivePassword, salt)
        val encryptedInitialPassword = if (!hasCustomPassword) {
            DataEncryptionService.encrypt(effectivePassword)
        } else {
            null
        }
        val now = System.currentTimeMillis()

        val sql = """
            INSERT INTO users (id, username, email, password_hash, password_salt, full_name, class_name, school_type, class_teacher, avatar_type, avatar_color_hex, avatar_url, role, has_custom_password, initial_password, is_two_factor_enabled, student_id, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, id)
            stmt.setString(2, request.username.trim())
            stmt.setString(3, request.email.trim())
            stmt.setString(4, hash)
            stmt.setString(5, salt)
            stmt.setString(6, request.fullName.trim())
            stmt.setString(7, request.className.trim())
            stmt.setString(8, request.schoolType.trim())
            stmt.setString(9, request.classTeacher.trim())
            stmt.setString(10, request.avatarType)
            stmt.setLong(11, request.avatarColorHex)
            stmt.setString(12, request.avatarUrl)
            stmt.setString(13, role)
            stmt.setBoolean(14, hasCustomPassword)
            stmt.setString(15, encryptedInitialPassword)
            stmt.setBoolean(16, isTwoFactorEnabled)
            stmt.setString(17, finalStudentId)
            stmt.setLong(18, now)
            stmt.setLong(19, now)
            stmt.executeUpdate()
        }

        // Initialize default task list for user
        val listSql = "INSERT INTO task_lists (id, user_id, title, updated_at) VALUES ('my_tasks', ?, 'Meine Aufgaben', ?) ON CONFLICT (school_id, id, user_id) DO NOTHING;"
        conn.prepareStatement(listSql).use { stmt ->
            stmt.setString(1, id)
            stmt.setLong(2, now)
            stmt.executeUpdate()
        }

        UserRecord(
            id = id,
            username = request.username.trim(),
            email = request.email.trim(),
            studentId = finalStudentId,
            passwordHash = hash,
            passwordSalt = salt,
            fullName = request.fullName.trim(),
            className = request.className.trim(),
            schoolType = request.schoolType.trim(),
            classTeacher = request.classTeacher.trim(),
            avatarType = request.avatarType,
            avatarColorHex = request.avatarColorHex,
            avatarUrl = request.avatarUrl,
            role = role,
            hasCustomPassword = hasCustomPassword,
            initialPassword = if (!hasCustomPassword) effectivePassword else null,
            isTwoFactorEnabled = isTwoFactorEnabled,
            createdAt = now,
            updatedAt = now
        )
    }

    suspend fun setHasCustomPassword(userId: String, hasCustom: Boolean): Boolean = DatabaseFactory.write { conn ->
        val sql = if (hasCustom) {
            "UPDATE users SET has_custom_password = TRUE, initial_password = NULL, updated_at = ? WHERE id = ?;"
        } else {
            "UPDATE users SET has_custom_password = FALSE, updated_at = ? WHERE id = ?;"
        }
        conn.prepareStatement(sql).use { stmt ->
            stmt.setLong(1, System.currentTimeMillis())
            stmt.setString(2, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun setTwoFactorEnabled(userId: String, enabled: Boolean): Boolean = DatabaseFactory.write { conn ->
        val sql = "UPDATE users SET is_two_factor_enabled = ?, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setBoolean(1, enabled)
            stmt.setLong(2, System.currentTimeMillis())
            stmt.setString(3, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun setTwoFactorTempSecret(userId: String, tempSecret: String?): Boolean = DatabaseFactory.write { conn ->
        val sql = "UPDATE users SET two_factor_temp_secret = ?, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, tempSecret?.let { DataEncryptionService.encrypt(it) })
            stmt.setLong(2, System.currentTimeMillis())
            stmt.setString(3, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun activateTwoFactor(userId: String, secret: String): Boolean = DatabaseFactory.write { conn ->
        val sql = "UPDATE users SET is_two_factor_enabled = TRUE, two_factor_secret = ?, two_factor_temp_secret = NULL, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, DataEncryptionService.encrypt(secret))
            stmt.setLong(2, System.currentTimeMillis())
            stmt.setString(3, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun disableTwoFactor(userId: String): Boolean = DatabaseFactory.write { conn ->
        val sql = "UPDATE users SET is_two_factor_enabled = FALSE, two_factor_secret = NULL, two_factor_temp_secret = NULL, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setLong(1, System.currentTimeMillis())
            stmt.setString(2, userId)
            stmt.executeUpdate() > 0
        }
    }

    private fun findByUsernameOrEmailSync(conn: java.sql.Connection, identifier: String): UserRecord? {
        val trimmed = identifier.trim()
        val withHash = if (trimmed.startsWith("#")) trimmed else "#$trimmed"
        val withoutHash = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed

        val sql = "SELECT * FROM users WHERE lower(username) = lower(?) OR lower(email) = lower(?) OR student_id = ? OR student_id = ? LIMIT 1;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, trimmed)
            stmt.setString(2, trimmed)
            stmt.setString(3, withHash)
            stmt.setString(4, withoutHash)
            stmt.executeQuery().use { rs ->
                return if (rs.next()) mapResultSet(rs) else null
            }
        }
    }

    suspend fun updateProfile(userId: String, request: UpdateProfileRequest): UserProfileDto? = DatabaseFactory.write { conn ->
        val current = findByIdSync(conn, userId) ?: return@write null
        val now = System.currentTimeMillis()

        val newFullName = request.fullName ?: current.fullName
        val newClassName = request.className ?: current.className
        val newSchoolType = request.schoolType ?: current.schoolType
        val newClassTeacher = request.classTeacher ?: current.classTeacher
        val newAvatarType = request.avatarType ?: current.avatarType
        val newAvatarColorHex = request.avatarColorHex ?: current.avatarColorHex
        val newAvatarUrl = if (request.avatarUrl != null) request.avatarUrl else current.avatarUrl

        val sql = """
            UPDATE users SET 
                full_name = ?, class_name = ?, school_type = ?, 
                class_teacher = ?, avatar_type = ?, avatar_color_hex = ?, avatar_url = ?, updated_at = ?
            WHERE id = ?;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, newFullName)
            stmt.setString(2, newClassName)
            stmt.setString(3, newSchoolType)
            stmt.setString(4, newClassTeacher)
            stmt.setString(5, newAvatarType)
            stmt.setLong(6, newAvatarColorHex)
            stmt.setString(7, newAvatarUrl)
            stmt.setLong(8, now)
            stmt.setString(9, userId)
            stmt.executeUpdate()
        }

        UserProfileDto(
            id = current.id,
            username = current.username,
            email = current.email,
            studentId = current.studentId,
            fullName = newFullName,
            className = newClassName,
            schoolType = newSchoolType,
            classTeacher = newClassTeacher,
            avatarType = newAvatarType,
            avatarColorHex = newAvatarColorHex,
            avatarUrl = newAvatarUrl,
            role = current.role,
            createdAt = current.createdAt
        )
    }

    suspend fun updateAvatar(userId: String, avatarType: String, avatarUrl: String?): UserProfileDto? = DatabaseFactory.write { conn ->
        val current = findByIdSync(conn, userId) ?: return@write null
        val now = System.currentTimeMillis()
        val sql = "UPDATE users SET avatar_type = ?, avatar_url = ?, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, avatarType)
            stmt.setString(2, avatarUrl)
            stmt.setLong(3, now)
            stmt.setString(4, userId)
            stmt.executeUpdate()
        }
        current.copy(
            avatarType = avatarType,
            avatarUrl = avatarUrl,
            updatedAt = now
        ).toDto()
    }

    suspend fun updatePassword(userId: String, newPasswordHash: String, newPasswordSalt: String): Boolean = DatabaseFactory.write { conn ->
        val sql = "UPDATE users SET password_hash = ?, password_salt = ?, has_custom_password = TRUE, initial_password = NULL, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, newPasswordHash)
            stmt.setString(2, newPasswordSalt)
            stmt.setLong(3, System.currentTimeMillis())
            stmt.setString(4, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun countUsers(): Int = DatabaseFactory.read { conn ->
        val sql = "SELECT COUNT(*) FROM users;"
        conn.createStatement().use { stmt ->
            stmt.executeQuery(sql).use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    suspend fun getAllUsers(): List<UserProfileDto> = DatabaseFactory.read { conn ->
        val sql = "SELECT * FROM users ORDER BY created_at DESC;"
        conn.createStatement().use { stmt ->
            stmt.executeQuery(sql).use { rs ->
                val list = mutableListOf<UserProfileDto>()
                while (rs.next()) {
                    list.add(mapResultSet(rs).toDto())
                }
                list
            }
        }
    }

    suspend fun adminUpdateUser(
        userId: String,
        username: String? = null,
        email: String? = null,
        fullName: String? = null,
        className: String? = null,
        schoolType: String? = null,
        classTeacher: String? = null,
        studentId: String? = null,
        role: String? = null
    ): UserProfileDto? = DatabaseFactory.write { conn ->
        val current = findByIdSync(conn, userId) ?: return@write null
        val now = System.currentTimeMillis()

        val newUsername = username?.trim() ?: current.username
        val newEmail = email?.trim() ?: current.email
        val newFullName = fullName?.trim() ?: current.fullName
        val newClassName = className?.trim() ?: current.className
        val newSchoolType = schoolType?.trim() ?: current.schoolType
        val newClassTeacher = classTeacher?.trim() ?: current.classTeacher
        val newStudentId = when {
            studentId == null -> current.studentId
            studentId.isBlank() -> ""
            studentId.trim().startsWith("#") -> studentId.trim()
            else -> "#${studentId.trim()}"
        }
        val newRole = role?.trim()?.uppercase()?.takeIf { it == "ADMIN" || it == "USER" } ?: current.role

        if (newUsername.isBlank()) {
            throw IllegalArgumentException("Benutzername darf nicht leer sein.")
        }
        if (newEmail.isBlank()) {
            throw IllegalArgumentException("E-Mail darf nicht leer sein.")
        }

        if (!newUsername.equals(current.username, ignoreCase = false)) {
            conn.prepareStatement("SELECT 1 FROM users WHERE lower(username) = lower(?) AND id != ? LIMIT 1").use { stmt ->
                stmt.setString(1, newUsername)
                stmt.setString(2, userId)
                stmt.executeQuery().use { rs ->
                    if (rs.next()) throw IllegalArgumentException("Der Benutzername \"$newUsername\" ist bereits vergeben.")
                }
            }
        }
        if (!newEmail.equals(current.email, ignoreCase = false)) {
            conn.prepareStatement("SELECT 1 FROM users WHERE lower(email) = lower(?) AND id != ? LIMIT 1").use { stmt ->
                stmt.setString(1, newEmail)
                stmt.setString(2, userId)
                stmt.executeQuery().use { rs ->
                    if (rs.next()) throw IllegalArgumentException("Die E-Mail \"$newEmail\" ist bereits vergeben.")
                }
            }
        }
        if (newStudentId.isNotBlank() && newStudentId != current.studentId) {
            conn.prepareStatement("SELECT 1 FROM users WHERE student_id = ? AND id != ? LIMIT 1").use { stmt ->
                stmt.setString(1, newStudentId)
                stmt.setString(2, userId)
                stmt.executeQuery().use { rs ->
                    if (rs.next()) throw IllegalArgumentException("Die Schüler-ID \"$newStudentId\" ist bereits vergeben.")
                }
            }
        }

        val sql = """
            UPDATE users SET
                username = ?, email = ?, student_id = ?, full_name = ?,
                class_name = ?, school_type = ?, class_teacher = ?,
                role = ?, updated_at = ?
            WHERE id = ?;
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, newUsername)
            stmt.setString(2, newEmail)
            stmt.setString(3, newStudentId)
            stmt.setString(4, newFullName)
            stmt.setString(5, newClassName)
            stmt.setString(6, newSchoolType)
            stmt.setString(7, newClassTeacher)
            stmt.setString(8, newRole)
            stmt.setLong(9, now)
            stmt.setString(10, userId)
            stmt.executeUpdate()
        }

        current.copy(
            username = newUsername,
            email = newEmail,
            studentId = newStudentId,
            fullName = newFullName,
            className = newClassName,
            schoolType = newSchoolType,
            classTeacher = newClassTeacher,
            role = newRole,
            updatedAt = now
        ).toDto()
    }

    suspend fun deleteUser(id: String): Boolean = DatabaseFactory.write { conn ->
        val sql = "DELETE FROM users WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, id)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun resetPassword(userId: String, newPasswordPlain: String): Boolean = DatabaseFactory.write { conn ->
        val salt = PasswordHasher.generateSalt()
        val hash = PasswordHasher.hashPassword(newPasswordPlain, salt)
        val encryptedInitial = DataEncryptionService.encrypt(newPasswordPlain)
        val now = System.currentTimeMillis()
        val sql = "UPDATE users SET password_hash = ?, password_salt = ?, has_custom_password = FALSE, initial_password = ?, updated_at = ? WHERE id = ?;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, hash)
            stmt.setString(2, salt)
            stmt.setString(3, encryptedInitial)
            stmt.setLong(4, now)
            stmt.setString(5, userId)
            stmt.executeUpdate() > 0
        }
    }

    suspend fun getSuggestedUsers(currentUserId: String): List<UserSearchResultDto> = DatabaseFactory.read { conn ->
        val sql = """
            SELECT id, username, full_name, class_name, avatar_type, avatar_color_hex, avatar_url, role 
            FROM users 
            WHERE id != ?
            ORDER BY full_name ASC 
            LIMIT 15;
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, currentUserId)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<UserSearchResultDto>()
                while (rs.next()) {
                    list.add(
                        UserSearchResultDto(
                            id = rs.getString("id"),
                            username = rs.getString("username"),
                            fullName = rs.getString("full_name"),
                            className = rs.getString("class_name") ?: "",
                            avatarType = rs.getString("avatar_type") ?: "initials",
                            avatarColorHex = rs.getLong("avatar_color_hex"),
                            avatarUrl = runCatching { rs.getString("avatar_url") }.getOrNull(),
                            role = rs.getString("role") ?: "USER"
                        )
                    )
                }
                list
            }
        }
    }

    suspend fun searchUsers(query: String, currentUserId: String): List<UserSearchResultDto> = DatabaseFactory.read { conn ->
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return@read emptyList()
        val sql = """
            SELECT id, username, full_name, class_name, avatar_type, avatar_color_hex, avatar_url, role 
            FROM users 
            WHERE id != ? AND (
                LOWER(username) LIKE ? OR 
                LOWER(full_name) LIKE ? OR 
                LOWER(email) LIKE ? OR 
                LOWER(student_id) LIKE ?
            )
            ORDER BY full_name ASC 
            LIMIT 20;
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            val pattern = "%$trimmed%"
            stmt.setString(1, currentUserId)
            stmt.setString(2, pattern)
            stmt.setString(3, pattern)
            stmt.setString(4, pattern)
            stmt.setString(5, pattern)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<UserSearchResultDto>()
                while (rs.next()) {
                    list.add(
                        UserSearchResultDto(
                            id = rs.getString("id"),
                            username = rs.getString("username"),
                            fullName = rs.getString("full_name"),
                            className = rs.getString("class_name") ?: "",
                            avatarType = rs.getString("avatar_type") ?: "initials",
                            avatarColorHex = rs.getLong("avatar_color_hex"),
                            avatarUrl = runCatching { rs.getString("avatar_url") }.getOrNull(),
                            role = rs.getString("role") ?: "USER"
                        )
                    )
                }
                list
            }
        }
    }

    private fun findByIdSync(conn: java.sql.Connection, id: String): UserRecord? {
        val sql = "SELECT * FROM users WHERE id = ? LIMIT 1;"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setString(1, id)
            stmt.executeQuery().use { rs ->
                return if (rs.next()) mapResultSet(rs) else null
            }
        }
    }
}
