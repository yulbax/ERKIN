package io.github.yulbax.erkin.data.server

const val TEST_GROUP_NAME = "Group"

suspend fun ServerRepository.add(raw: String, fileName: String? = null): ServerOperationResult =
    add(raw, fileName, AddTarget.Main(TEST_GROUP_NAME))
