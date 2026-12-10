package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.XAccountEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface XAccountDao {
    @Query("SELECT * FROM x_accounts ORDER BY createdAt DESC, id DESC")
    fun observeAllXAccounts(): Flow<List<XAccountEntity>>

    @Query("SELECT * FROM x_accounts ORDER BY createdAt DESC, id DESC")
    suspend fun getAllXAccounts(): List<XAccountEntity>

    @Query(
        "SELECT * FROM x_accounts WHERE LOWER(username) = LOWER(:username) AND LOWER(email) = LOWER(:email) LIMIT 1"
    )
    suspend fun findByUsernameAndEmail(username: String, email: String): XAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertXAccount(account: XAccountEntity): Long

    @Update
    suspend fun updateXAccount(account: XAccountEntity)

    @Query("DELETE FROM x_accounts WHERE id = :id")
    suspend fun deleteXAccountById(id: Long)

    @Query("DELETE FROM x_accounts")
    suspend fun deleteAllXAccounts()
}
